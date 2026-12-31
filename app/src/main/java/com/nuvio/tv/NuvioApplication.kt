package com.nuvio.tv

import android.content.Context
import android.os.Build
import android.os.StrictMode
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.nuvio.tv.core.image.CustomPosterFallbackInterceptor
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.gif.GifDecoder
import coil3.gif.AnimatedImageDecoder
import coil3.svg.SvgDecoder
import coil3.request.crossfade
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.bitmapFactoryMaxParallelism

import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import okio.Path.Companion.toOkioPath
import com.nuvio.tv.core.analytics.AppExitReporter
import com.nuvio.tv.core.diagnostics.SentryInitializer
import com.nuvio.tv.core.iptv.refresh.IptvRefreshScheduler
import com.nuvio.tv.core.analytics.PostHogPrivacy
import com.nuvio.tv.core.image.StaleWhileRevalidateCacheStrategy
import com.nuvio.tv.core.runtime.PluginRuntimeHooks
import com.nuvio.tv.core.sync.RealtimeSyncInvalidationService
import com.nuvio.tv.core.sync.StartupSyncService
import com.nuvio.tv.core.sync.androidtv.AndroidTvChannelSyncService
import com.nuvio.tv.core.network.IPv4FirstDns
import com.nuvio.tv.core.network.NoDelaySocketFactory
import com.nuvio.tv.data.local.ImagePerformancePreferences
import com.nuvio.tv.data.local.SentrySettingsDataStore
import com.nuvio.tv.data.mediaserver.ServerUserStateProjection
import com.nuvio.tv.data.simkl.SimklAnimeIdPreferenceHolder
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import com.posthog.PostHog
import com.posthog.PostHogBeforeSend
import com.posthog.logs.PostHogBeforeSendLog
import dagger.hilt.android.HiltAndroidApp
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

@HiltAndroidApp
class NuvioApplication : com.nuvio.tv.core.network.WorkspaceApplication(), SingletonImageLoader.Factory, Configuration.Provider {

    private val analyticsConsentScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * TUVORA-ANDROID-TV-1V: every start-up PostHog call (setup, register, optIn/optOut) and exit
     * reporting runs here, in order, never on Main (see AnalyticsStartup).
     */
    private val analyticsLane = com.nuvio.tv.core.telemetry.AnalyticsStartup.Lane.newThread()

    @Inject lateinit var startupSyncService: StartupSyncService
    @Inject lateinit var recEventLogger: com.nuvio.tv.core.rec.RecEventLogger
    @Inject lateinit var androidTvChannelSyncService: AndroidTvChannelSyncService
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var iptvRefreshScheduler: IptvRefreshScheduler
    // Eager so LiveEngineMemory is loaded from disk before the first live tune reads it (§3.7).
    @Inject lateinit var liveEngineMemoryStore: com.nuvio.tv.core.memory.LiveEngineMemoryStore
    // Eagerly created so its accountId->dnsProvider mirror is warm before the first playback needs
    // it (its init observes the account store); otherwise a very-early first live/VOD play could
    // miss its playlist's DoH provider and fall back to system DNS.
    @Inject lateinit var playlistDnsResolver: com.nuvio.tv.core.iptv.dns.PlaylistDnsResolver
    @Inject lateinit var xtreamTmdbResolver: com.nuvio.tv.core.iptv.match.XtreamTmdbResolver
    @Inject lateinit var realtimeSyncInvalidationService: RealtimeSyncInvalidationService
    @Inject lateinit var m3uIdRekeyer: com.nuvio.tv.core.iptv.M3uIdRekeyer
    @Inject lateinit var sentrySettingsDataStore: SentrySettingsDataStore
    @Inject lateinit var imagePerformancePreferences: ImagePerformancePreferences
    @Inject lateinit var simklAnimeIdPreferenceHolder: SimklAnimeIdPreferenceHolder
    @Inject lateinit var xtreamIptvSearchProvider: com.nuvio.tv.core.iptv.XtreamIptvSearchProvider
    @Inject lateinit var serverUserStateProjection: ServerUserStateProjection
    @Inject lateinit var serverTrust: com.nuvio.tv.data.mediaserver.ServerTrust
    @Inject lateinit var serverRepository: com.nuvio.tv.data.mediaserver.ServerRepository
    @Inject lateinit var xtreamAccountStore: com.nuvio.tv.data.local.XtreamAccountStore
    @Inject lateinit var credentialMigration: com.nuvio.tv.core.security.IptvCredentialMigration
    @Inject lateinit var iptvHomeContributor: com.nuvio.tv.core.iptv.home.IptvHomeSectionContributor

    // Route WorkManager through Hilt so @HiltWorker workers get their dependencies injected.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    companion object {
        // Fork: third-party PostHog telemetry is disabled by default (empty token = inert).
        const val POSTHOG_PROJECT_TOKEN = ""
        const val POSTHOG_HOST = "https://us.i.posthog.com"

        /**
         * Shared cookie jar for CloudStream extension HTTP requests.
         * Accessible so the player's OkHttpClient can share cookies
         * obtained during scraping (e.g., session tokens needed for playback).
         */
        val extensionCookieJar: CookieJar = object : CookieJar {
            private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val hostCookies = store[url.host] ?: return emptyList()
                synchronized(hostCookies) {
                    return hostCookies.filter { cookie ->
                        cookie.expiresAt > System.currentTimeMillis()
                    }
                }
            }

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val hostCookies = store.getOrPut(url.host) { mutableListOf() }
                synchronized(hostCookies) {
                    cookies.forEach { newCookie ->
                        hostCookies.removeAll { it.name == newCookie.name }
                        hostCookies.add(newCookie)
                    }
                }
            }
        }
    }

    override fun attachBaseContext(base: Context) {
        if (com.nuvio.tv.core.network.WorkspaceRestartActivity.isRestartProcess(base)) {
            super.attachBaseContext(base)
            return
        }
        // Install only prevalidated, device-encrypted files before Hilt, providers or DataStore open them.
        val workspace = com.nuvio.tv.core.network.BackendWorkspaceStore.wrap(base)
        com.nuvio.tv.core.profile.ProfileCopyJournal.recover(workspace)
        com.nuvio.tv.core.backup.RestoreTransaction.installOrRecover(workspace)
        com.nuvio.tv.core.backup.RestoreSyncHold.initialize(workspace)
        attachWorkspace(base, workspace)
    }

    override fun onCreate() {
        // The restart helper must not construct Hilt's account graph or open any stores.
        if (com.nuvio.tv.core.network.WorkspaceRestartActivity.isRestartProcess(this)) return
        super.onCreate()
        com.nuvio.tv.core.contracts.HomeSectionContributorRegistry.register(iptvHomeContributor)
        analyticsConsentScope.launch { credentialMigration.migrateExistingProfiles() }
        com.nuvio.tv.data.mediaserver.ServerMediaRouting.router = com.nuvio.tv.data.mediaserver.ServerMediaRouter(serverTrust)
        // Unverified TLS for playback is an IPTV-panel-only fallback; a media-server host is never eligible.
        com.nuvio.tv.core.contracts.PlaybackTrustHosts.registerMediaServerHostPredicate("servers") { host ->
            serverRepository.uiState.value.connections.any { connection ->
                com.nuvio.tv.core.contracts.PlaybackTlsPolicy.normalize(
                    runCatching { java.net.URI(connection.address).host }.getOrNull()
                ) == host
            }
        }
        analyticsConsentScope.launch {
            xtreamAccountStore.accounts.collect { com.nuvio.tv.core.iptv.IptvPanelHosts.setAccounts(it) }
        }
        // Own sources register into the plural source ports (id predicates, search) before anything asks.
        com.nuvio.tv.core.iptv.IptvSourceRegistrations.register(xtreamIptvSearchProvider)
        // Resolve the memory tier once, before anything sizes a cache from it.
        com.nuvio.tv.core.memory.AndroidMemoryTierProbe.tier(this)
        // Startup journal — foundational to the durable resolver backoff and the crash-loop recovery
        // gate. Initialize before any risky optional work (warm-ups, workers) is scheduled below.
        com.nuvio.tv.core.journal.StartupJournalStore.initialize(this)
        // Recovery gate DECISION ONLY here (Application.onCreate runs for headless worker/JobService
        // starts too, so opening a UI attempt here would falsely accumulate startup failures). This
        // only sweeps + decides safe mode; the UI-launch attempt is opened in MainActivity. In safe
        // mode the resolver warm-up + IPTV refresh worker + channel sync withhold their heavy work.
        com.nuvio.tv.core.journal.StartupJournal.decideStartupMode()
        // Breadcrumbs persist locally so AppExitReporter can attribute a process death on the
        // NEXT launch; their live-event side goes through PostHog and is consent-gated by the
        // SDK like every other capture.
        com.nuvio.tv.core.analytics.Breadcrumbs.crashWriter =
            object : com.nuvio.tv.core.analytics.Breadcrumbs.CrashWriter {
                override fun onScreen(name: String) {
                    // First real screen = interactive shell reached — resets the crash-loop counter.
                    com.nuvio.tv.core.journal.StartupJournal.markInteractiveReached()
                    AppExitReporter.recordRoute(this@NuvioApplication, name)
                }

                override fun onPlaybackStarted(kind: String, engine: String, surface: String) {
                    AppExitReporter.recordPlaybackStarted(this@NuvioApplication, kind, engine, surface)
                }

                override fun onPlaybackStopped() {
                    AppExitReporter.recordPlaybackStopped(this@NuvioApplication)
                }
            }
        val app = this
        if (POSTHOG_PROJECT_TOKEN.isNotBlank()) {
            com.nuvio.tv.core.telemetry.AnalyticsStartup.begin(
                analyticsLane,
                object : com.nuvio.tv.core.telemetry.AnalyticsStartup.Sdk {
                    override fun setup() = PostHogAndroid.setup(
                        app,
                        PostHogAndroidConfig(
                            apiKey = POSTHOG_PROJECT_TOKEN,
                            host = POSTHOG_HOST
                        ).apply {
                            // Capture uncaught exceptions as $exception events (where the app breaks).
                            errorTrackingConfig.autoCapture = true
                            // Stay opted-out until the persisted consent collector settles right behind setup.
                            optOut = true
                            // This consent is for crash diagnostics, not general product analytics.
                            captureApplicationLifecycleEvents = false
                            captureScreenViews = false
                            sendFeatureFlagEvent = false
                            preloadFeatureFlags = false
                            surveys = false
                            // Deep-link autocapture records Intent.data verbatim, including OAuth code/state.
                            captureDeepLinks = false
                            // Explicit privacy defaults: remote config must never activate replay, screenshots,
                            // logcat collection, tracing headers, or the structured-log upload path.
                            sessionReplay = false
                            sessionReplayConfig.screenshot = false
                            sessionReplayConfig.captureLogcat = false
                            tracingHeaders = emptyList()
                            logs.addBeforeSend(PostHogBeforeSendLog { null })
                            addBeforeSend(PostHogBeforeSend { event ->
                                if (PostHogPrivacy.shouldDropEvent(event.event)) null
                                else event.copy(
                                    properties = PostHogPrivacy.sanitize(event.properties.orEmpty()).toMutableMap(),
                                )
                            })
                            // Upload queued events quickly after launch: a crash queued by the previous
                            // run must ship before the user navigates back into whatever crashed
                            // (the default 30s starved uploads during crash-loops).
                            flushIntervalSeconds = 10
                            // SDK logcat diagnostics in debug builds only.
                            debug = BuildConfig.DEBUG
                        }
                    )

                    override fun register(key: String, value: Any) = PostHog.register(key, value)
                },
            ) {
                listOf(PostHogPrivacy.GEOIP_DISABLE_PROPERTY to true)
            }
            analyticsConsentScope.launch {
                var pendingExitsReported = false
                sentrySettingsDataStore.enabled.distinctUntilChanged().collect { enabled ->
                    val reportExitsNow = enabled && !pendingExitsReported
                    if (reportExitsNow) pendingExitsReported = true
                    analyticsLane.submit {
                        if (enabled) PostHog.optIn() else PostHog.optOut()
                        if (reportExitsNow) AppExitReporter.reportPendingExits(this@NuvioApplication)
                    }
                }
            }
        }
        // Upstream's Sentry: inert without a SENTRY_DSN (the fork's crash reporter is PostHog);
        // kept wired so future upstream merges stay clean.
        SentryInitializer.start(this, sentrySettingsDataStore)
        PluginRuntimeHooks.onApplicationCreate(this)
        // Restores anything a previous process left unsent and starts the flush timer. Guarded
        // because nothing about recommendation telemetry may ever prevent the app from starting.
        runCatching { recEventLogger.start() }
        androidTvChannelSyncService.start()
        if (BuildConfig.REALTIME_SYNC_ENABLED) {
            realtimeSyncInvalidationService.start()
        }
        // Keep the IPTV auto-refresh worker scheduled to the shortest enabled playlist interval.
        iptvRefreshScheduler.start()
        // B64: moves saved M3U refs onto the login-free ids once each catalog is rebuilt under them.
        runCatching { m3uIdRekeyer.start() }
        // Warm the Xtream match indexes off the critical path so the first play/search
        // doesn't pay the full-catalog download (minutes on budget boxes).
        xtreamTmdbResolver.warmUpAll()
        serverUserStateProjection.start()
        // Load locale synchronously so it's available before Activity.attachBaseContext.
        // SharedPreferences reads are fast (cached in memory after first access).
        val tag = getSharedPreferences("app_locale", Context.MODE_PRIVATE)
            .getString("locale_tag", null)
        LocaleCache.localeTag = tag ?: ""
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when (com.nuvio.tv.core.memory.MemoryTrimPolicy.classify(level)) {
            com.nuvio.tv.core.memory.MemoryTrimAction.BACKGROUND_TRIM ->
                com.nuvio.tv.core.memory.AppMemory.trimCaches()
            com.nuvio.tv.core.memory.MemoryTrimAction.FOREGROUND_PRESSURE ->
                com.nuvio.tv.core.memory.AppMemory.onPressure()
            com.nuvio.tv.core.memory.MemoryTrimAction.NONE -> Unit
        }
        if (com.nuvio.tv.core.memory.MemoryTrimPolicy.shouldCompactPlaybackCache(level)) {
            com.nuvio.tv.core.image.PlaybackImageCache.trimForPlayback()
        }
        AppExitReporter.recordMemorySnapshot(this, "trim_memory", level)
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        com.nuvio.tv.core.memory.AppMemory.onPressure()
        com.nuvio.tv.core.image.PlaybackImageCache.trimForPlayback()
        AppExitReporter.recordMemorySnapshot(this, "low_memory", android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    override fun newImageLoader(context: android.content.Context): ImageLoader {
        val imageBaseClient by lazy {
            val imageDispatcher = okhttp3.Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
            }
            OkHttpClient.Builder()
                .apply { com.nuvio.tv.core.network.withOfficialHostGuard(this) }
                .dispatcher(imageDispatcher)
                .dns(IPv4FirstDns())
                .socketFactory(NoDelaySocketFactory)
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .callTimeout(8, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    try {
                        chain.proceed(chain.request())
                    } catch (e: java.net.SocketTimeoutException) {
                        chain.withConnectTimeout(3, TimeUnit.SECONDS)
                            .withReadTimeout(4, TimeUnit.SECONDS)
                            .proceed(chain.request())
                    }
                }
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor(com.nuvio.tv.core.diagnostics.HttpTraceInterceptor("IMG"))
                .build()
        }
        // A media-server host the user pinned (self-signed, trust on first use) is fetched through a client
        // that trusts exactly that pin; every other host keeps normal validation. Derived from the base client,
        // so the dispatcher, timeouts and trace interceptor carry over; revalidation shares this client.
        val imageOkHttpClient by lazy {
            imageBaseClient.newBuilder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    val pinned = com.nuvio.tv.data.mediaserver.ServerMediaRouting.router
                        ?.pinnedClient(request.url.toString(), imageBaseClient)
                    if (pinned != null) pinned.newCall(request).execute() else chain.proceed(request)
                }
                .build()
        }

        val imageLoaderRef: () -> ImageLoader = { SingletonImageLoader.get(this) }
        val tier = com.nuvio.tv.core.memory.AndroidMemoryTierProbe.tier(this)

        return ImageLoader.Builder(this)
            .components {
                add(CustomPosterFallbackInterceptor())
                if (Build.VERSION.SDK_INT >= 28) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(SvgDecoder.Factory())
                // Lean image client (no HTTP cache — Coil's DiskCache owns caching, no cookie jar) with
                // bounded dispatcher + timeouts; stale-while-revalidate so dynamic posters refresh.
                add(
                    coil3.network.okhttp.OkHttpNetworkFetcherFactory(
                        callFactory = { imageOkHttpClient },
                        cacheStrategy = {
                            StaleWhileRevalidateCacheStrategy(
                                revalidationClient = { imageOkHttpClient },
                                imageLoaderProvider = imageLoaderRef,
                            )
                        },
                    )
                )
            }
            .memoryCache {
                // 0.33 of the largeHeap memory class allowed a ~127MB bitmap cache,
                // which helped push 2GB boxes into swap-thrash. Cap it from the memory
                // tier (LOW 32 / MID 64 / HIGH 96 MiB) and register it in the budget
                // registry so the trim hooks can drop it; posters are RGB565+inexact
                // so even the LOW cap fits several screens' worth.
                val cap = com.nuvio.tv.core.memory.MemoryTierPolicy.imageMemoryCacheBytes(tier)
                val cache = MemoryCache.Builder().maxSizeBytes(cap).build()
                com.nuvio.tv.core.memory.AppMemory.registry
                    .register("image_memory_cache", cap, priority = 0) { cache.clear() }
                com.nuvio.tv.core.image.PlaybackImageCache.attach(cache)
                cache
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(200L * 1024 * 1024)
                    .build()
            }
            .crossfade(false)
            .precision(coil3.size.Precision.INEXACT)
            .allowHardware(true)
            .allowRgb565(true)
            .bitmapFactoryMaxParallelism(
                if (tier == com.nuvio.tv.core.memory.MemoryTier.LOW) 3 else 4
            )
            .build()
    }
}
