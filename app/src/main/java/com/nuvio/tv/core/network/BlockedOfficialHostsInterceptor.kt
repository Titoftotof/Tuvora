package com.nuvio.tv.core.network

import java.io.IOException
import java.net.URI
import java.net.HttpURLConnection
import java.net.URL
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * Defense-in-depth runtime kill-switch ensuring this personal fork:
 *  1) Allows Supabase auth/sync exclusively against the pinned personal project URL.
 *  2) Blocks direct requests AND HTTP redirects to official Tuvora/Nuvio or analytics hosts
 *     on every OkHttp client (application layer, network/redirect layer, and DNS layer).
 */
internal object OfficialHostGuard {
    const val PERSONAL_SUPABASE_HOST = "athgklmjipltuskdfvov.supabase.co"
    const val PERSONAL_SUPABASE_URL = "https://$PERSONAL_SUPABASE_HOST"

    private val blockedExactHosts = setOf(
        "qsonncwknzdixurjyqap.supabase.co",
        "qsonncwknzdixurjyqap.functions.supabase.co",
        "addon.thekush.dev",
        "us.i.posthog.com",
        "eu.i.posthog.com",
        "app.posthog.com",
    )

    private val blockedSuffixDomains = setOf(
        "tuvora.co",
        "nuvio.tv",
    )

    fun isPersonalSupabaseUrl(url: String): Boolean = runCatching {
        val uri = URI(url.trim().trimEnd('/'))
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.rawUserInfo == null &&
            uri.fragment == null &&
            uri.rawQuery == null &&
            (uri.port == -1 || uri.port == 443) &&
            (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/") &&
            uri.host.equals(PERSONAL_SUPABASE_HOST, ignoreCase = true)
    }.getOrDefault(false)

    fun requirePersonalSupabaseUrl(url: String) {
        check(isPersonalSupabaseUrl(url)) {
            val host = runCatching { URI(url).host }.getOrNull()
            "Supabase endpoint is pinned exclusively to $PERSONAL_SUPABASE_URL (rejected host: $host)"
        }
    }

    fun isBlockedHost(host: String?): Boolean {
        val normalized = host?.trim()?.trimEnd('.')?.lowercase().orEmpty()
        if (normalized.isEmpty()) return false
        if (normalized in blockedExactHosts) return true
        return blockedSuffixDomains.any { domain ->
            normalized == domain || normalized.endsWith(".$domain")
        }
    }

    fun isPersonalRequest(url: HttpUrl): Boolean =
        url.isHttps && url.host == PERSONAL_SUPABASE_HOST && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty()

    // MPV handles local files and non-HTTP streams as well as web URLs.
    fun permitsMedia(raw: String): Boolean {
        val url = raw.trim()
        if (url.startsWith("http:", true) || url.startsWith("https:", true)) {
            val parsed = url.toHttpUrlOrNull() ?: return false
            return !isBlockedHost(parsed.host)
        }
        if (!url.contains("://")) return true
        return !isBlockedHost(runCatching { URI(url).host }.getOrNull())
    }

    fun requireAllowedUrl(url: String) {
        val host = runCatching { URI(url).host }.getOrNull()
        check(!isBlockedHost(host)) { "Blocked official or telemetry host: $host" }
    }
}

/**
 * Installed as BOTH an application interceptor and a network interceptor via [withOfficialHostGuard]:
 * - Application layer blocks direct requests before DNS/connect.
 * - Network layer inspects EVERY redirect hop before writing headers/body AND inspects 3xx
 *   Location headers before OkHttp follows a redirect to a blocked host.
 */
internal class BlockedOfficialHostsInterceptor(private val personalOnly: Boolean = false) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (OfficialHostGuard.isBlockedHost(host) ||
            (personalOnly && !OfficialHostGuard.isPersonalRequest(request.url))) {
            throw IOException("Blocked request to official/telemetry host: $host")
        }
        val response = chain.proceed(request)
        if (response.code in 300..399) {
            val location = response.header("Location")
            val target = location?.let { request.url.resolve(it) }
            val targetHost = target?.host
            // Direct REST/Edge Function calls also use shared clients. Keep their credentials
            // and POST bodies on this project even when the target isn't on the block list.
            val pinned = personalOnly || host == OfficialHostGuard.PERSONAL_SUPABASE_HOST
            if (OfficialHostGuard.isBlockedHost(targetHost) ||
                (pinned && location != null && (target == null || !OfficialHostGuard.isPersonalRequest(target)))) {
                response.close()
                throw IOException("Blocked redirect to official/telemetry host: $targetHost")
            }
        }
        return response
    }
}

internal fun OkHttpClient.Builder.withOfficialHostGuard(personalOnly: Boolean = false): OkHttpClient.Builder =
    addInterceptor(BlockedOfficialHostsInterceptor(personalOnly))
        .addNetworkInterceptor(BlockedOfficialHostsInterceptor(personalOnly))

/** For legacy single-hop requests. Redirect-capable clients use guarded OkHttp instead. */
internal fun URL.openGuardedConnection(): HttpURLConnection {
    val parsed = toExternalForm().toHttpUrlOrNull()
    if (parsed == null || !host.equals(parsed.host, true) || OfficialHostGuard.isBlockedHost(parsed.host)) {
        throw IOException("Blocked HTTP destination")
    }
    return (openConnection() as HttpURLConnection).apply { instanceFollowRedirects = false }
}

@JvmName("applyOfficialHostGuard")
internal fun withOfficialHostGuard(builder: OkHttpClient.Builder): OkHttpClient.Builder =
    builder.withOfficialHostGuard()
