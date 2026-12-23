package com.nuvio.tv.core.image

import coil3.memory.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackImageCacheTest {
    private val mb = 1024L * 1024L

    private fun newCache(maxMb: Long): MemoryCache =
        MemoryCache.Builder().maxSizeBytes(maxMb * mb).build()

    @Test
    fun `reduces cache during playback and restores previous limit on exit`() {
        val budget = PlaybackImageCacheBudget(playbackMaxBytes = 16 * mb)
        val cache = newCache(64)
        budget.attach(cache)

        budget.setPlaybackActive(true)
        assertEquals(16 * mb, cache.maxSize)

        budget.setPlaybackActive(false)
        assertEquals(64 * mb, cache.maxSize)
    }

    @Test
    fun `trimForPlayback compacts to 8MB and still restores original limit on exit`() {
        val budget = PlaybackImageCacheBudget(playbackMaxBytes = 16 * mb)
        val cache = newCache(32)
        budget.attach(cache)

        budget.setPlaybackActive(true)
        assertEquals(16 * mb, cache.maxSize)

        budget.trimForPlayback()
        assertEquals(8 * mb, cache.maxSize)

        budget.setPlaybackActive(false)
        assertEquals(32 * mb, cache.maxSize)
    }

    @Test
    fun `does not raise a smaller cache limit`() {
        val budget = PlaybackImageCacheBudget(playbackMaxBytes = 16 * mb)
        val cache = newCache(12)
        budget.attach(cache)

        budget.setPlaybackActive(true)
        assertEquals(12 * mb, cache.maxSize)

        budget.setPlaybackActive(false)
        assertEquals(12 * mb, cache.maxSize)
    }

    @Test
    fun `preserves externally changed maxSize on restore`() {
        val budget = PlaybackImageCacheBudget(playbackMaxBytes = 16 * mb)
        val cache = newCache(64)
        budget.attach(cache)

        budget.setPlaybackActive(true)
        assertEquals(16 * mb, cache.maxSize)

        // Simulate another memory-pressure policy lowering the limit meanwhile.
        cache.maxSize = 4 * mb
        budget.setPlaybackActive(false)
        assertEquals(4 * mb, cache.maxSize)
    }
}
