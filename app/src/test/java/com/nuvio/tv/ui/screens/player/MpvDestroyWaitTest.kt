package com.nuvio.tv.ui.screens.player

import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvDestroyWaitTest {

    @Test
    fun `returns Completed immediately when future is already done`() {
        val future = CompletableFuture.completedFuture(Unit)
        assertEquals(MpvDestroyWaitResult.Completed, MpvDestroyWait.await(future, timeoutMs = 500L))
    }

    @Test
    fun `returns Completed when teardown finishes within budget`() {
        val future = CompletableFuture<Unit>()
        thread(isDaemon = true) {
            Thread.sleep(40L)
            future.complete(Unit)
        }
        assertEquals(MpvDestroyWaitResult.Completed, MpvDestroyWait.await(future, timeoutMs = 1_000L))
    }

    @Test
    fun `returns TimedOut without hanging when teardown is wedged`() {
        val future = CompletableFuture<Unit>()
        val startedNs = System.nanoTime()

        val result = MpvDestroyWait.await(future, timeoutMs = 120L)

        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNs)
        assertEquals(MpvDestroyWaitResult.TimedOut, result)
        assertTrue("Expected bounded wait near 120ms, got ${elapsedMs}ms", elapsedMs in 80L..1_000L)

        // If the wedged teardown eventually finishes later, a subsequent retry succeeds.
        future.complete(Unit)
        assertEquals(MpvDestroyWaitResult.Completed, MpvDestroyWait.await(future, timeoutMs = 120L))
    }

    @Test
    fun `returns Failed immediately when teardown completes exceptionally`() {
        val cause = IllegalStateException("destroy failed")
        val future = CompletableFuture<Unit>().apply { completeExceptionally(cause) }

        val result = MpvDestroyWait.await(future, timeoutMs = 1_000L)

        assertTrue("Expected Failed result, got $result", result is MpvDestroyWaitResult.Failed)
        assertSame(cause, (result as MpvDestroyWaitResult.Failed).cause)
    }

    @Test
    fun `returns Interrupted and preserves interrupt flag when waiting thread is interrupted`() {
        val future = CompletableFuture<Unit>()
        val waiter = Thread.currentThread()
        val interrupter = thread(isDaemon = true) {
            Thread.sleep(50L)
            waiter.interrupt()
        }

        val result = MpvDestroyWait.await(future, timeoutMs = 2_000L)
        interrupter.join(1_000L)

        assertEquals(MpvDestroyWaitResult.Interrupted, result)
        assertTrue("Interrupt flag must be preserved", Thread.interrupted())
    }
}
