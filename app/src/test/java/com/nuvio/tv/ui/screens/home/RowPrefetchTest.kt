package com.nuvio.tv.ui.screens.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RowPrefetchTest {
    @Test
    fun rapidNavigationSkipsTransientRowsAndResumesAfterSettling() = runTest {
        val settled = MutableStateFlow(false)
        var starts = 0
        var cancellations = 0
        backgroundScope.launch {
            settled.whileRowSettled {
                starts++
                try {
                    awaitCancellation()
                } finally {
                    cancellations++
                }
            }
        }
        runCurrent()
        settled.value = true
        advanceTimeBy(100)
        settled.value = false
        advanceTimeBy(200)
        assertEquals(0, starts)

        settled.value = true
        advanceTimeBy(151)
        assertEquals(1, starts)
        settled.value = false
        runCurrent()
        assertEquals(1, cancellations)

        settled.value = true
        advanceTimeBy(151)
        assertEquals(2, starts)
    }
}
