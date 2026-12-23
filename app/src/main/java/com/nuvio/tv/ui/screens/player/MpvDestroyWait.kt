package com.nuvio.tv.ui.screens.player

import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Bounded wait helper for an in-flight asynchronous libmpv teardown.
 *
 * `NuvioMpvSurfaceView.ensureInitialized()` runs on the main thread when re-opening MPV after
 * `releasePlayer()`. Waiting unboundedly on `destroyJob.get()` causes an ANR whenever a wedged
 * native demuxer/VO delays `mpv.destroy()` (or if teardown fails without completing the future).
 * Keeping the wait well under Android's 5s ANR window lets callers fail fast and fall back to
 * ExoPlayer or surface a clean playback error.
 */
internal sealed interface MpvDestroyWaitResult {
    data object Completed : MpvDestroyWaitResult
    data object TimedOut : MpvDestroyWaitResult
    data class Failed(val cause: Throwable?) : MpvDestroyWaitResult
    data object Interrupted : MpvDestroyWaitResult
}

internal object MpvDestroyWait {
    const val DEFAULT_TIMEOUT_MS: Long = 1_500L

    fun await(destroyJob: Future<*>, timeoutMs: Long = DEFAULT_TIMEOUT_MS): MpvDestroyWaitResult {
        val boundedMs = timeoutMs.coerceAtLeast(0L)
        return try {
            destroyJob.get(boundedMs, TimeUnit.MILLISECONDS)
            MpvDestroyWaitResult.Completed
        } catch (_: TimeoutException) {
            MpvDestroyWaitResult.TimedOut
        } catch (e: ExecutionException) {
            MpvDestroyWaitResult.Failed(e.cause ?: e)
        } catch (e: CancellationException) {
            MpvDestroyWaitResult.Failed(e)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            MpvDestroyWaitResult.Interrupted
        }
    }
}
