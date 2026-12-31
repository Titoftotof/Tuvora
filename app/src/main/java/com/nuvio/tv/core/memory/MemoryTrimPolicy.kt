package com.nuvio.tv.core.memory

import android.content.ComponentCallbacks2

internal enum class MemoryTrimAction {
    NONE,
    FOREGROUND_PRESSURE,
    BACKGROUND_TRIM,
}

/**
 * Maps Android [ComponentCallbacks2] trim levels to cache/pressure actions.
 *
 * Fire OS 8 (Android 11 / API 30) and older Android TV boxes still dispatch foreground
 * pressure callbacks (`TRIM_MEMORY_RUNNING_LOW`, `TRIM_MEMORY_RUNNING_CRITICAL`) before
 * `lmkd` kills the foreground process, as well as deeper background levels
 * (`TRIM_MEMORY_MODERATE`, `TRIM_MEMORY_COMPLETE`). Android 14+ only dispatches
 * `TRIM_MEMORY_UI_HIDDEN` and `TRIM_MEMORY_BACKGROUND`, which also map to
 * [MemoryTrimAction.BACKGROUND_TRIM].
 */
internal object MemoryTrimPolicy {
    @Suppress("DEPRECATION")
    fun classify(level: Int): MemoryTrimAction = when {
        level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> MemoryTrimAction.BACKGROUND_TRIM
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> MemoryTrimAction.FOREGROUND_PRESSURE
        else -> MemoryTrimAction.NONE
    }

    @Suppress("DEPRECATION")
    fun shouldCompactPlaybackCache(level: Int): Boolean =
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
}
