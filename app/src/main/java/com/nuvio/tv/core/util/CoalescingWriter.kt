package com.nuvio.tv.core.util

import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Runs [write] on [scope] with at most one write in flight. Requests arriving while a write runs
 * are folded into a single follow-up write, so a burst (several addon manifests landing at startup)
 * costs one or two disk writes instead of one per request. [write] must read the latest state
 * itself, so the follow-up always persists everything requested so far.
 *
 * Meant for synchronous persistence (e.g. SharedPreferences.commit()) on a background dispatcher:
 * unlike apply(), nothing is left queued for the Main thread to flush when the Activity stops.
 */
class CoalescingWriter(
    private val scope: CoroutineScope,
    private val tag: String = "CoalescingWriter",
    private val write: suspend () -> Unit
) {
    private val pending = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    fun request() {
        pending.set(true)
        if (running.compareAndSet(false, true)) {
            scope.launch { drain() }
        }
    }

    private suspend fun drain() {
        while (true) {
            try {
                while (pending.getAndSet(false)) {
                    try {
                        write()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(tag, "Coalesced write failed", e)
                    }
                }
            } finally {
                running.set(false)
            }
            // A request may have slipped in between the last check and releasing the flag; its
            // caller saw running == true and did not launch, so pick it up here.
            if (!pending.get() || !running.compareAndSet(false, true)) return
        }
    }
}
