package com.nuvio.tv.core.image

import coil3.memory.MemoryCache

/**
 * Temporarily lowers Coil's in-memory image cache while full-screen playback is active, freeing
 * Java heap for video buffers on constrained TV devices while keeping recent artwork available
 * for player controls. Restores the exact previous limit on exit (preserving any external change).
 */
object PlaybackImageCache {
    private val budget = PlaybackImageCacheBudget()

    fun setPlaybackActive(playing: Boolean) = budget.setPlaybackActive(playing)

    fun trimForPlayback() = budget.trimForPlayback()

    // Attaching lazily avoids creating an ImageLoader merely to reduce its cache.
    internal fun attach(cache: MemoryCache) = budget.attach(cache)
}

internal class PlaybackImageCacheBudget(
    private val playbackMaxBytes: Long = 16L * 1024 * 1024,
) {
    private var cache: MemoryCache? = null
    private var playing = false
    private var compact = false
    private var previousMaxBytes: Long? = null
    private var appliedMaxBytes: Long? = null

    init {
        require(playbackMaxBytes >= 0)
    }

    @Synchronized
    fun attach(cache: MemoryCache) {
        if (this.cache === cache) return
        restore()
        this.cache = cache
        if (playing) reduce()
    }

    @Synchronized
    fun setPlaybackActive(playing: Boolean) {
        if (this.playing == playing) return
        this.playing = playing
        compact = false
        if (playing) reduce() else restore()
    }

    @Synchronized
    fun trimForPlayback() {
        if (!playing || compact) return
        compact = true
        val cache = cache ?: return
        if (cache.maxSize != appliedMaxBytes) return
        val limit = minOf(cache.maxSize, COMPACT_BYTES)
        appliedMaxBytes = limit
        cache.maxSize = limit
    }

    private companion object {
        const val COMPACT_BYTES = 8L * 1024 * 1024
    }

    private fun reduce() {
        val cache = cache ?: return
        val previous = cache.maxSize
        val limited = minOf(previous, playbackMaxBytes, if (compact) COMPACT_BYTES else Long.MAX_VALUE)
        previousMaxBytes = previous
        appliedMaxBytes = limited
        // Coil evicts its oldest strong references when maxSize is reduced. Images currently
        // displayed by the player remain owned by UI; disk artwork stays intact.
        cache.maxSize = limited
    }

    private fun restore() {
        val previous = previousMaxBytes
        val applied = appliedMaxBytes
        val cache = cache
        // A separate memory-pressure policy may have changed the limit meanwhile. Preserve it.
        if (previous != null && applied != null && cache?.maxSize == applied) {
            cache.maxSize = previous
        }
        previousMaxBytes = null
        appliedMaxBytes = null
    }
}
