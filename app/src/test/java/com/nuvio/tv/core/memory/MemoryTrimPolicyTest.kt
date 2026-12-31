package com.nuvio.tv.core.memory

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class MemoryTrimPolicyTest {

    @Test
    fun `running moderate does not trigger cache eviction`() {
        assertEquals(
            MemoryTrimAction.NONE,
            MemoryTrimPolicy.classify(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE),
        )
        assertFalse(MemoryTrimPolicy.shouldCompactPlaybackCache(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
    }

    @Test
    fun `foreground low and critical trigger foreground pressure and playback trim`() {
        assertEquals(
            MemoryTrimAction.FOREGROUND_PRESSURE,
            MemoryTrimPolicy.classify(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW),
        )
        assertEquals(
            MemoryTrimAction.FOREGROUND_PRESSURE,
            MemoryTrimPolicy.classify(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL),
        )
        assertTrue(MemoryTrimPolicy.shouldCompactPlaybackCache(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(MemoryTrimPolicy.shouldCompactPlaybackCache(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
    }

    @Test
    fun `ui hidden and all background trim levels trigger background trim`() {
        val levels = listOf(
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        )
        for (level in levels) {
            assertEquals("level=$level", MemoryTrimAction.BACKGROUND_TRIM, MemoryTrimPolicy.classify(level))
            assertTrue("level=$level", MemoryTrimPolicy.shouldCompactPlaybackCache(level))
        }
    }
}
