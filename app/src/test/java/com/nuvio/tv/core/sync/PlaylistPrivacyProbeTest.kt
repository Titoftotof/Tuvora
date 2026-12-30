package com.nuvio.tv.core.sync

import android.app.Application
import com.nuvio.tv.core.iptv.PlaylistKeyAdoption
import com.nuvio.tv.core.iptv.PlaylistKeyRekeyer
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.iptv.content.M3UParser
import com.nuvio.tv.core.network.SyncBackendDefaults
import com.nuvio.tv.core.network.SyncBackendSupabaseProvider
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.PlaylistPushSnapshot
import com.nuvio.tv.data.local.XtreamAccountStore
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.net.URI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
class PlaylistPrivacyProbeTest {
    @Test fun inspectPlaylistPushWithoutNetwork() = runBlocking {
        val entries = mutableListOf<String>()
        requireNotNull(javaClass.getResourceAsStream("/TuvoraPrivacyProbe.m3u")).bufferedReader().use { reader ->
            M3UParser.parseStream(reader) { entries.add(it.url) }
        }
        val channel = URI(entries.single())
        val parts = channel.path.split('/')
        val base = "https://${channel.host}"
        val account = XtreamAccount(id = "probe-1", name = "Probe", baseUrl = base, username = parts[2], password = parts[3])
        val url = "$base/get.php?username=${parts[2]}&password=${parts[3]}"
        val remote = account.copy(id = "probe-2", sourceType = XtreamAccount.SOURCE_URL,
            baseUrl = url, username = "", password = "")
        val file = remote.copy(id = "probe-3", sourceType = XtreamAccount.SOURCE_FILE,
            baseUrl = "", fileName = "TuvoraPrivacyProbe.m3u")
        val accounts = listOf(account, remote, file)
        val store = mockk<XtreamAccountStore>(relaxUnitFun = true)
        coEvery { store.accountsForProfile(1) } returns accounts
        coEvery { store.canPushFullReplace(1) } returns true
        coEvery { store.loadPlaylistSyncStateRaw(1) } returns null
        val rekeyer = mockk<PlaylistKeyRekeyer>()
        coEvery { rekeyer.adoptFromPull(1, emptyList()) } returns PlaylistKeyAdoption.Result(emptyList(), emptyList())
        coEvery { store.pushSnapshot(1) } returns PlaylistPushSnapshot(1, true, accounts)
        val profiles = mockk<ProfileManager>()
        every { profiles.activeProfileId } returns MutableStateFlow(1)
        val personal = SyncBackendDefaults.hosted()
        val official = SyncBackendDefaults.nuvio()
        assertNotEquals(URI(personal.supabaseUrl).host, URI(official.supabaseUrl).host)
        for (backend in listOf(personal, official)) {
            // Capture the serialized PostgREST request in memory. No real key, session or socket.
            val engine = MockEngine { request ->
                when (request.url.encodedPath.substringAfterLast('/')) {
                    "sync_pull_iptv_playlists_v2" -> respond("""{"revision":0,"playlists":[]}""")
                    "sync_push_iptv_playlists_v2" -> respond("""{"status":"ok","revision":1}""")
                    else -> respond("[]")
                }
            }
            val client = createSupabaseClient(backend.normalizedSupabaseUrl, "sb_publishable_fake") {
                httpEngine = engine
                install(Postgrest)
            }
            try {
                val provider = mockk<SyncBackendSupabaseProvider>()
                every { provider.postgrest } returns client.postgrest
                val service = XtreamAccountSyncService(provider, mockk(), store, profiles,
                    mockk(), mockk(relaxed = true), rekeyer, mockk(relaxed = true), mockk(relaxed = true))
                service.pushToRemote().getOrThrow()
                service.runV2Sync().getOrThrow()
                val requests = engine.requestHistory
                assertEquals(listOf("sync_push_iptv_playlists", "sync_pull_iptv_playlists_v2",
                    "sync_push_iptv_playlists_v2"), requests.map { it.url.encodedPath.substringAfterLast('/') })
                requests.forEach { assertEquals(URI(backend.normalizedSupabaseUrl).host, it.url.host) }
                for (request in listOf(requests.first(), requests.last())) {
                    val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                    val rows = body.getValue("p_playlists").jsonArray
                    assertEquals(JsonPrimitive(parts[2]), rows[0].jsonObject["username"])
                    assertEquals(JsonPrimitive(parts[3]), rows[0].jsonObject["password"])
                    assertEquals(JsonPrimitive(url), rows[1].jsonObject["url"])
                    assertEquals(JsonPrimitive(file.fileName), rows[2].jsonObject["file_name"])
                    assertFalse(rows[2].toString().contains(parts[3]))
                    assertFalse(body.toString().contains(entries.single()))
                }
            } finally {
                client.close()
            }
        }
    }
}
