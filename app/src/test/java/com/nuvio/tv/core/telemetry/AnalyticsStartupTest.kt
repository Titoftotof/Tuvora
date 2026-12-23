package com.nuvio.tv.core.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AnalyticsStartupTest {

    private class RecordingSdk : AnalyticsStartup.Sdk {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val threads: MutableList<Thread> = Collections.synchronizedList(mutableListOf())

        private fun note(call: String) {
            threads += Thread.currentThread()
            calls += call
        }

        override fun setup() = note("setup")
        override fun register(key: String, value: Any) = note("register:$key=$value")
    }

    @Test
    fun setupAndSuperPropertiesNeverRunOnTheCallingThread() {
        val sdk = RecordingSdk()
        val lane = AnalyticsStartup.Lane.newThread()
        val caller = Thread.currentThread()

        AnalyticsStartup.begin(lane, sdk) { listOf("\$geoip_disable" to true) }
        val drained = CountDownLatch(1)
        lane.submit { drained.countDown() }

        assertTrue("lane drained", drained.await(5, TimeUnit.SECONDS))
        assertTrue("SDK was called", sdk.threads.isNotEmpty())
        assertTrue("no SDK call ran on the caller thread", sdk.threads.none { it === caller })
    }

    @Test
    fun setupThenSuperPropertiesThenWhateverWasQueuedBehindThem() {
        val sdk = RecordingSdk()
        val lane = AnalyticsStartup.Lane.newThread()
        val done = CountDownLatch(1)

        AnalyticsStartup.begin(lane, sdk) { listOf("\$geoip_disable" to true) }
        lane.submit { sdk.calls += "opt_in" }
        lane.submit { sdk.calls += "report_exits"; done.countDown() }

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(
            "order on the lane",
            listOf("setup", "register:\$geoip_disable=true", "opt_in", "report_exits"),
            sdk.calls.toList(),
        )
    }

    @Test
    fun aFailingStepDoesNotStopTheLane() {
        val lane = AnalyticsStartup.Lane.newThread()
        val done = CountDownLatch(1)

        lane.submit { error("boom") }
        lane.submit { done.countDown() }

        assertTrue("later steps still run", done.await(5, TimeUnit.SECONDS))
    }
}
