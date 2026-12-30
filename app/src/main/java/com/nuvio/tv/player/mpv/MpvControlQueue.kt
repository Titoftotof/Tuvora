package com.nuvio.tv.player.mpv

import com.nuvio.tv.core.diagnostics.LogRedaction
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * The single mpv control thread ("mpv-ctl"), extracted from NuvioMpvSurfaceView into the fork-owned
 * engine package (research/tv-player-mpv-engine-ownership.md, A4b). Every mpv write (property set,
 * command, seek, teardown) runs here, serialized in submission order: `mpv_set_property`/`mpv_command`
 * take the mpv core lock, and on a wedged live demuxer a write on the main thread blocks >5s → ANR.
 * See [[nuvio-mpv-anr-fix]].
 *
 * The lifecycle predicates are supplied by the surface view (which owns `initialized`/`nativeCoreAlive`/
 * the instance id) so a stale write can never touch a core that has been re-created underneath it —
 * the double-check (before submit + inside the runnable) is the core-swap guard.
 */
internal class MpvControlQueue(
    private val currentInstanceId: () -> Long,
    private val isInitialized: () -> Boolean,
    private val isCoreAlive: () -> Boolean,
) {
    private val exec = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mpv-ctl").apply { isDaemon = true }
    }
    @Volatile private var retired = false

    /**
     * Queue a guarded control write. No-ops if the core is not live now, and again (on the ctl thread)
     * if the core was torn down / re-created between submit and execution.
     */
    fun submit(block: () -> Unit) {
        val instanceId = currentInstanceId()
        if (retired || !isInitialized() || !isCoreAlive() || instanceId <= 0L) {
            // Loud drop: a silently discarded control write here has already cost a field bug
            // (guide zaps that never loaded — the picture stayed on the previous channel with no
            // trace). Every gate decision must be visible in logcat.
            android.util.Log.w(
                TAG,
                "drop@submit retired=$retired init=${isInitialized()} coreAlive=${isCoreAlive()} instance=$instanceId"
            )
            return
        }
        runCatching {
            exec.execute {
                if (retired || !isCoreAlive() || currentInstanceId() != instanceId) {
                    android.util.Log.w(
                        TAG,
                        "drop@execute retired=$retired coreAlive=${isCoreAlive()} " +
                            "instance=${currentInstanceId()} (submitted=$instanceId)"
                    )
                    return@execute
                }
                runCatching(block).onFailure {
                    android.util.Log.w(TAG, "control write threw: ${LogRedaction.text(it.message)}")
                }
            }
        }.onFailure {
            android.util.Log.w(TAG, "executor rejected control write: ${it.message}")
        }
    }

    private companion object {
        private const val TAG = "MpvControlQueue"
    }

    /**
     * Queue the ordered teardown (unguarded — it runs the destroy itself, after any queued writes)
     * and retire this queue so no later write can touch a freed core and the daemon thread exits
     * once teardown completes.
     */
    fun retire(block: () -> Unit): Future<*> {
        retired = true
        val future = exec.submit(block)
        exec.shutdown()
        return future
    }
}
