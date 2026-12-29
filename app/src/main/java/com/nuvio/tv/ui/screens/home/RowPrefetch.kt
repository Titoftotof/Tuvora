package com.nuvio.tv.ui.screens.home

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** Delay only the start. Loss of focus or renewed scrolling cancels even an in-flight load. */
internal suspend fun Flow<Boolean>.whileRowSettled(prefetch: suspend () -> Unit) {
    distinctUntilChanged().collectLatest { settled ->
        if (settled) {
            delay(150)
            prefetch()
        }
    }
}
