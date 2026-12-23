package com.nuvio.tv.core.telemetry

import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Start-up of the analytics SDK, off the calling (main) thread.
 *
 * TUVORA-ANDROID-TV-1V (Background ANR during a headless start): `PostHog.register` right after
 * `PostHogAndroid.setup` in Application.onCreate blocked Main on SharedPreferences loading.
 * Every start-up SDK call runs on one [Lane], in submission order: [begin] sets the SDK up and
 * registers super properties first, and whatever is queued behind it (opt state, exit report,
 * later consent changes) runs after.
 */
object AnalyticsStartup {

    /** The SDK calls [begin] makes. Production: PostHogAndroid.setup + PostHog.register. */
    interface Sdk {
        fun setup()
        fun register(key: String, value: Any)
    }

    /** One background thread; steps run in submission order and a failing step never stops the next. */
    class Lane(private val executor: Executor) {
        fun submit(step: () -> Unit) = executor.execute { runCatching(step) }

        companion object {
            const val THREAD_NAME = "startup-analytics"

            fun newThread(): Lane = Lane(
                Executors.newSingleThreadExecutor { r -> Thread(r, THREAD_NAME).apply { isDaemon = true } },
            )
        }
    }

    /**
     * Queues SDK setup, then [superProperties] (computed on the lane), each registered in order.
     * Returns immediately.
     */
    fun begin(lane: Lane, sdk: Sdk, superProperties: () -> List<Pair<String, Any>>) {
        lane.submit {
            sdk.setup()
            superProperties().forEach { (key, value) -> runCatching { sdk.register(key, value) } }
        }
    }
}
