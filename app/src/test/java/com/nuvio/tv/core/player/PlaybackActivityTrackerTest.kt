package com.nuvio.tv.core.player

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackActivityTrackerTest {

    @Test
    fun startsIdleAndTracksRefCountedPlayers() {
        val tracker = PlaybackActivityTracker()
        assertFalse(tracker.isPlaybackActive())
        assertFalse(tracker.isActive.value)

        tracker.onPlayerStarted()
        assertTrue(tracker.isPlaybackActive())
        assertTrue(tracker.isActive.value)

        tracker.onPlayerStarted()
        tracker.onPlayerStopped()
        assertTrue("stays active while second player is open", tracker.isPlaybackActive())

        tracker.onPlayerStopped()
        assertFalse(tracker.isPlaybackActive())
        assertFalse(tracker.isActive.value)

        // Extra stop never underflows below zero
        tracker.onPlayerStopped()
        assertFalse(tracker.isPlaybackActive())
        tracker.onPlayerStarted()
        assertTrue(tracker.isPlaybackActive())
    }

    @Test
    fun awaitIdleReturnsImmediatelyWhenIdle() = runTest {
        val tracker = PlaybackActivityTracker()
        tracker.awaitIdle()
        assertFalse(tracker.isPlaybackActive())
    }

    @Test
    fun awaitIdleSuspendsUntilPlaybackStops() = runTest {
        val tracker = PlaybackActivityTracker()
        tracker.onPlayerStarted()

        var resumed = false
        val waiter = async {
            tracker.awaitIdle()
            resumed = true
        }
        yield()
        assertFalse("must stay suspended while playing", resumed)

        tracker.onPlayerStopped()
        waiter.await()
        assertTrue("must resume once playback stops", resumed)
    }
}
