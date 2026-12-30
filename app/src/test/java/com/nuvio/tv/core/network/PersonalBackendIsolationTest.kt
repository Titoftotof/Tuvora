package com.nuvio.tv.core.network

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.NuvioApplication
import com.nuvio.tv.core.analytics.DIAGNOSTICS_DEFAULT_ENABLED
import com.nuvio.tv.core.iptv.ProviderSetupConfig
import com.nuvio.tv.core.party.partyInviteLink
import io.mockk.mockk
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.UnknownHostException

/**
 * Verifies that this fork:
 * - defaults strictly to the pinned personal Supabase backend (never official or arbitrary Supabase),
 * - blocks both direct requests and HTTP redirects to official/telemetry hosts,
 * - blocks official/telemetry hosts at the DNS resolver layer too,
 * - protects every OkHttpClient.Builder across main + full source sets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class PersonalBackendIsolationTest {

    private fun resetWorkspaceSingleton() {
        val field = BackendWorkspaceStore::class.java.getDeclaredField("selected")
        field.isAccessible = true
        field.set(BackendWorkspaceStore, null)
    }

    @Before
    fun setUp() {
        resetWorkspaceSingleton()
    }

    @After
    fun tearDown() {
        resetWorkspaceSingleton()
    }

    @Test
    fun `fresh install always selects personal hosted Supabase backend`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("backend_workspaces_v1", Context.MODE_PRIVATE).edit().clear().commit()

        BackendWorkspaceStore.initialize(context)

        assertEquals(SYNC_BACKEND_HOSTED_ID, BackendWorkspaceStore.active.backendId)
        assertFalse(BackendWorkspaceStore.active.legacy)
    }

    @Test
    fun `switching the selection preserves both personal layouts without importing official data`() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val prefs = base.getSharedPreferences("backend_workspaces_v1", Context.MODE_PRIVATE)
        val identity = BackendWorkspaceStore.identity(SyncBackendDefaults.hosted())
        val old = BackendWorkspaceStore.contextFor(base,
            BackendWorkspaceStore.Workspace("nuvio", "nuvio_test", false))
        val privateFile = File(old.filesDir, "old-session")
        privateFile.writeText("fake session")
        for (legacy in listOf(false, true)) {
            resetWorkspaceSingleton()
            val expected = BackendWorkspaceStore.Workspace("hosted", identity, legacy)
            val personal = BackendWorkspaceStore.contextFor(base, expected)
            File(personal.filesDir, "playlist-test").writeText("personal-$legacy")
            prefs.edit().clear().putString("selected", "nuvio")
                .putString("legacy_identity", if (legacy) identity else null).commit()
            BackendWorkspaceStore.initialize(base)
            assertEquals(expected, BackendWorkspaceStore.active)
            val reopened = BackendWorkspaceStore.contextFor(base, BackendWorkspaceStore.active)
            assertEquals("personal-$legacy", File(reopened.filesDir, "playlist-test").readText())
            assertFalse(File(reopened.filesDir, "old-session").exists())
            assertEquals("fake session", privateFile.readText())
        }
    }

    @Test
    fun `stored official selection is forcibly migrated back to personal hosted backend`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("backend_workspaces_v1", Context.MODE_PRIVATE)
            .edit().putString("selected", SYNC_BACKEND_NUVIO_ID).commit()

        BackendWorkspaceStore.initialize(context)

        assertEquals(SYNC_BACKEND_HOSTED_ID, BackendWorkspaceStore.active.backendId)
        assertEquals(
            SYNC_BACKEND_HOSTED_ID,
            context.getSharedPreferences("backend_workspaces_v1", Context.MODE_PRIVATE).getString("selected", null)
        )
    }

    @Test
    fun `supabase allowlist accepts ONLY the pinned personal project URL`() {
        assertTrue(OfficialHostGuard.isPersonalSupabaseUrl("https://athgklmjipltuskdfvov.supabase.co"))
        assertTrue(OfficialHostGuard.isPersonalSupabaseUrl("https://athgklmjipltuskdfvov.supabase.co/"))

        val rejectedUrls = listOf(
            "https://qsonncwknzdixurjyqap.supabase.co",
            "https://other-project.supabase.co",
            "http://athgklmjipltuskdfvov.supabase.co",
            "https://athgklmjipltuskdfvov.supabase.co.evil.test",
            "https://user:pass@athgklmjipltuskdfvov.supabase.co",
            "https://athgklmjipltuskdfvov.supabase.co:8443",
            "https://athgklmjipltuskdfvov.supabase.co/extra",
            "",
        )
        for (url in rejectedUrls) {
            assertFalse("must reject non-personal Supabase URL: $url", OfficialHostGuard.isPersonalSupabaseUrl(url))
            val forgedHosted = SyncBackendDefaults.hosted().copy(supabaseUrl = url)
            assertFalse("hosted config with forged URL must be unusable: $url", forgedHosted.isUsableClientConfig())
        }
        assertTrue(SyncBackendDefaults.hosted().isUsableClientConfig())
    }

    @Test
    fun `official backend cannot be resolved or selected`() {
        assertNull(SyncBackendDefaults.byId(SYNC_BACKEND_NUVIO_ID))
        val personal = SyncBackendDefaults.hosted()
        assertEquals(SYNC_BACKEND_HOSTED_ID, personal.id)
        assertEquals(OfficialHostGuard.PERSONAL_SUPABASE_URL, personal.normalizedSupabaseUrl)
        assertFalse(personal.tvLoginWebBaseUrl.contains("tuvora.co", ignoreCase = true))
        assertFalse(personal.tvLoginWebBaseUrl.contains("qsonncwknzdixurjyqap", ignoreCase = true))

        val repo = SyncBackendRepository(OkHttpClient(), { mockk(relaxed = true) })
        val selectable = repo.debugSelectableBackends()
        assertTrue(selectable.size <= 1)
        selectable.forEach { assertEquals(SYNC_BACKEND_HOSTED_ID, it.id) }
    }

    @Test
    fun `runtime host guard blocks direct requests and DNS lookups to official hosts`() {
        val blocked = listOf(
            "https://qsonncwknzdixurjyqap.supabase.co/rest/v1/rpc/sync_push_iptv_playlists",
            "https://qsonncwknzdixurjyqap.functions.supabase.co/tv-login-approve",
            "https://tuvora.co/iptv-pairing/",
            "https://api.tuvora.co/s/preview",
            "https://addon.thekush.dev/api/bridge",
            "https://us.i.posthog.com/batch/",
            "https://nuvio.tv/api/supporters",
        )
        val client = OkHttpClient.Builder()
            .withOfficialHostGuard()
            .dns(IPv4FirstDns())
            .build()
        for (url in blocked) {
            val host = URI(url).host
            assertTrue("expected blocked: $url", OfficialHostGuard.isBlockedHost(host))
            val thrown = runCatching {
                client.newCall(Request.Builder().url(url).build()).execute()
            }.exceptionOrNull()
            assertTrue("expected IOException for $url, got $thrown", thrown is IOException)
            assertTrue(thrown?.message.orEmpty().contains("Blocked request"))

            val dnsThrown = runCatching { IPv4FirstDns().lookup(host) }.exceptionOrNull()
            assertTrue("expected UnknownHostException for DNS $host, got $dnsThrown", dnsThrown is UnknownHostException)
        }

        val allowed = listOf(
            BuildConfig.SUPABASE_URL,
            BuildConfig.TV_LOGIN_WEB_BASE_URL,
            BuildConfig.IPTV_PAIRING_WEB_BASE_URL,
            "https://api.github.com/repos/Titoftotof/Tuvora/releases/latest",
            "https://api.themoviedb.org/3/configuration",
        )
        for (url in allowed) {
            assertFalse("expected allowed: $url", OfficialHostGuard.isBlockedHost(URI(url).host))
            OfficialHostGuard.requireAllowedUrl(url)
        }
    }

    @Test
    fun `HTTP redirects toward official or telemetry hosts are blocked before following`() {
        val server = MockWebServer()
        server.start()
        try {
            val targets = listOf(
                "https://tuvora.co/steal",
                "https://qsonncwknzdixurjyqap.supabase.co/rest/v1/rpc/sync_push_iptv_playlists",
                "https://us.i.posthog.com/capture/",
                "https://addon.thekush.dev/api/bridge",
            )
            val client = OkHttpClient.Builder()
                .withOfficialHostGuard()
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

            for (target in targets) {
                server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", target))
                val thrown = runCatching {
                    client.newCall(Request.Builder().url(server.url("/hop")).build()).execute().use { }
                }.exceptionOrNull()
                assertTrue("expected IOException blocking redirect to $target, got $thrown", thrown is IOException)
                assertTrue(
                    "expected redirect block message for $target, got: ${thrown?.message}",
                    thrown?.message.orEmpty().contains("Blocked redirect")
                )
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `every OkHttpClient Builder in production source installs withOfficialHostGuard`() {
        val root = generateSequence(File(System.getProperty("user.dir") ?: ".").canonicalFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java").isDirectory }
            ?: error("Cannot locate project root")
        val sourceRoots = listOf(
            File(root, "app/src/main/java"),
            File(root, "app/src/full/java"),
        ).filter { it.isDirectory }

        val unguarded = mutableListOf<String>()
        for (srcRoot in sourceRoots) {
            srcRoot.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                .forEach { file ->
                    val lines = file.readLines()
                    lines.forEachIndexed { idx, line ->
                        if (line.contains("OkHttpClient.Builder()") && !line.trimStart().startsWith("//") && !line.trimStart().startsWith("*")) {
                            val window = lines.subList(idx, minOf(lines.size, idx + 8)).joinToString("\n")
                            if (!window.contains("withOfficialHostGuard")) {
                                unguarded += "${file.relativeTo(root)}:${idx + 1}"
                            }
                        }
                    }
                }
        }
        assertEquals("Every OkHttpClient.Builder() must install withOfficialHostGuard()", emptyList<String>(), unguarded)
    }

    @Test
    fun `shared clients cannot redirect a Supabase POST to another origin`() {
        // A synthetic interceptor returns a redirect without opening any socket.
        val client = OkHttpClient.Builder().withOfficialHostGuard()
            .addInterceptor { chain ->
                okhttp3.Response.Builder().request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1).code(307).message("Temporary Redirect")
                    .header("Location", "https://other.example.test/receive")
                    .body("".toResponseBody()).build()
            }.build()
        val request = Request.Builder().url(OfficialHostGuard.PERSONAL_SUPABASE_URL + "/rest/v1/rpc/test")
            .post("fake".toRequestBody()).build()
        val thrown = runCatching { client.newCall(request).execute().use { } }.exceptionOrNull()
        assertTrue(thrown is IOException && thrown.message.orEmpty().contains("Blocked redirect"))
    }

    @Test
    fun `native media and single-hop connections reject blocked hosts before connecting`() {
        assertTrue(OfficialHostGuard.isBlockedHost("API.TUVORA.CO."))
        assertFalse(OfficialHostGuard.permitsMedia("https://nuvio.tv./media"))
        assertFalse(OfficialHostGuard.permitsMedia("https://example.test@addon.thekush.dev/path"))
        assertTrue(OfficialHostGuard.permitsMedia("content://media/1"))
        assertTrue(OfficialHostGuard.permitsMedia("https://video.example.test/live"))
        val error = runCatching { java.net.URL("https://nuvio.tv./").openGuardedConnection() }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    @Test
    fun `Supabase transport rejects other origins before DNS even outside the denylist`() {
        val client = OkHttpClient.Builder().withOfficialHostGuard(personalOnly = true)
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> = error("Unexpected DNS")
            })
            .build()
        for (url in listOf("https://other.example.test/", "http://athgklmjipltuskdfvov.supabase.co/",
            "https://athgklmjipltuskdfvov.supabase.co:444/")) {
            val result = runCatching { client.newCall(okhttp3.Request.Builder().url(url).build()).execute() }
            assertTrue(result.exceptionOrNull() is IOException)
        }
    }

    @Test
    fun `build config and telemetry endpoints exclude official servers`() {
        assertEquals("", BuildConfig.SENTRY_DSN)
        assertEquals("", BuildConfig.SUPABASE_FALLBACK_URL)
        assertEquals("", BuildConfig.PLAYBACK_REPORTS_BASE_URL)
        assertEquals("", BuildConfig.UNIQUE_CONTRIBUTIONS_BASE_URL)
        assertEquals("", BuildConfig.SYNC_BACKEND_MANIFEST_URL)
        assertEquals("Titoftotof", BuildConfig.GITHUB_OWNER)
        assertEquals("Tuvora", BuildConfig.GITHUB_REPO)
        assertFalse(BuildConfig.IPTV_PAIRING_WEB_BASE_URL.contains("tuvora.co", ignoreCase = true))
        assertEquals("titoftotof.github.io", URI(BuildConfig.IPTV_PAIRING_WEB_BASE_URL).host)
        assertEquals("titoftotof.github.io", URI(BuildConfig.TV_LOGIN_WEB_BASE_URL).host)
        assertEquals("", BuildConfig.PROVIDER_SETUP_BASE_URL)
        assertEquals("", ProviderSetupConfig.BASE_URL)
        assertEquals("", BuildConfig.SUPPORTERS_API_BASE_URL)
        assertEquals("", NuvioApplication.POSTHOG_PROJECT_TOKEN)
        assertFalse(DIAGNOSTICS_DEFAULT_ENABLED)
        assertFalse(partyInviteLink("ABC234", isCustomServer = false).contains("tuvora.co", ignoreCase = true))
    }
}
