package com.nuvio.tv.player.mpv

import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies per-core queue retirement: an in-flight write finishes before teardown, unstarted
 * queued writes and post-retire writes are skipped (never touching a dying/freed core), and a
 * stuck retiring queue never blocks a new session's queue.
 */
class MpvControlQueueTest {

    @Test(timeout = 10_000)
    fun `retire waits for in-flight write, skips unstarted queued writes, and runs teardown last`() {
        val order = Collections.synchronizedList(mutableListOf<String>())
        val startedFirst = CountDownLatch(1)
        val blockFirst = CountDownLatch(1)
        val queue = MpvControlQueue(
            currentInstanceId = { 1L },
            isInitialized = { true },
            isCoreAlive = { true },
        )

        queue.submit {
            startedFirst.countDown()
            blockFirst.await(5, TimeUnit.SECONDS)
            order += "write-1"
        }
        assertTrue("first write started", startedFirst.await(2, TimeUnit.SECONDS))
        queue.submit { order += "queued-before-retire" }

        val retired = queue.retire { order += "teardown" }
        queue.submit { order += "after-retire" }

        blockFirst.countDown()
        retired.get(5, TimeUnit.SECONDS)

        assertEquals(listOf("write-1", "teardown"), order)
    }

    @Test(timeout = 10_000)
    fun `a stuck retiring queue does not block a fresh session queue`() {
        val stuck = CountDownLatch(1)
        val oldQueue = MpvControlQueue({ 1L }, { true }, { true })
        oldQueue.retire { stuck.await(5, TimeUnit.SECONDS) }

        val newQueue = MpvControlQueue({ 2L }, { true }, { true })
        val ran = CountDownLatch(1)
        newQueue.submit { ran.countDown() }

        assertTrue("fresh queue ran without waiting on stuck teardown", ran.await(2, TimeUnit.SECONDS))
        stuck.countDown()
        newQueue.retire { }.get(2, TimeUnit.SECONDS)
    }

    @Test
    fun `a core that did not close in time renews its Surface so a retry gets a picture (d752571)`() {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir"))).canonicalFile) {
            it.parentFile
        }.first { File(it, "app/src/main").isDirectory }
        val view = File(root, "app/src/main/java/com/nuvio/tv/ui/screens/player/NuvioMpvSurfaceView.kt").readText()
        assertTrue("TimedOut must trigger surface renewal", view.contains("needsFreshSurface = true"))
        assertTrue("ensureInitialized must call renewSurface()", view.contains("renewSurface()"))
        val renew = view.substringAfter("private fun renewSurface(", "")
        val goneAt = renew.indexOf("View.GONE")
        assertTrue("hiding with GONE drops the stuck Surface", goneAt >= 0)
        assertTrue("showing with VISIBLE makes a fresh Surface", renew.indexOf("View.VISIBLE") > goneAt)
    }
}
