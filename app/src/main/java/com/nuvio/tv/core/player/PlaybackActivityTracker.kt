package com.nuvio.tv.core.player

import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Thrown by background catalog/EPG maintenance jobs to abort cleanly mid-batch when video playback
 * starts, without tripping failure backoffs or corrupting partially committed state.
 */
internal class PlaybackDeferredException :
    CancellationException("Deferred while video playback is active")

/**
 * Process-wide count of active internal players. Background maintenance (IPTV auto-refresh worker,
 * Xtream catalog index warm-up/refresh, XMLTV EPG ingest, and failing Realtime reconnects) consults
 * this and yields/defers while a stream is playing so heavy CPU, flash I/O, and GC churn cannot
 * cause 4K playback micro-freezes on memory-constrained TV sticks.
 *
 * A player increments on start and decrements when released; the count is best-effort (a killed
 * process resets it to 0, which is correct — nothing is playing after a restart).
 */
@Singleton
class PlaybackActivityTracker @Inject constructor() {
    private val activePlayers = AtomicInteger(0)
    private val _isActive = MutableStateFlow(false)

    /** Observable playback state so background tasks can suspend cleanly until playback stops. */
    val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

    fun onPlayerStarted() {
        val count = activePlayers.incrementAndGet()
        _isActive.value = count > 0
    }

    fun onPlayerStopped() {
        val count = activePlayers.updateAndGet { current ->
            if (current > 0) current - 1 else 0
        }
        _isActive.value = count > 0
    }

    /** True while any internal player is active. */
    fun isPlaybackActive(): Boolean = activePlayers.get() > 0

    /** Suspends while any internal player is active, returning immediately when idle. */
    suspend fun awaitIdle() {
        if (!isPlaybackActive()) return
        isActive.first { !it }
    }
}
