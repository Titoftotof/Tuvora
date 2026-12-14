package com.nuvio.tv.core.util

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoalescingWriterTest {

    @Test
    fun `folds bursts arriving during an active write into one follow-up write`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val writes = AtomicInteger(0)
        var latestValue = 0
        val writtenValues = mutableListOf<Int>()

        val writer = CoalescingWriter(this) {
            val count = writes.incrementAndGet()
            if (count == 1) {
                gate.await()
            }
            writtenValues.add(latestValue)
        }

        latestValue = 1
        writer.request()
        // Advance just enough for the first write to start and suspend on gate
        testScheduler.runCurrent()
        assertEquals(1, writes.get())

        // Burst of 5 more requests while the first write is in flight
        for (v in 2..6) {
            latestValue = v
            writer.request()
        }

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, writes.get())
        assertEquals(listOf(6, 6), writtenValues)
    }

    @Test
    fun `recovers after a failing write and serves subsequent requests`() = runTest {
        val attempts = AtomicInteger(0)
        val writer = CoalescingWriter(this) {
            if (attempts.incrementAndGet() == 1) {
                throw IllegalStateException("disk busy")
            }
        }

        writer.request()
        advanceUntilIdle()
        assertEquals(1, attempts.get())

        writer.request()
        advanceUntilIdle()
        assertEquals(2, attempts.get())
    }
}
