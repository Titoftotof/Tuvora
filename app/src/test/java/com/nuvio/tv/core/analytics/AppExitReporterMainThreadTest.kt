package com.nuvio.tv.core.analytics

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class AppExitReporterMainThreadTest {

    private class RecordingContext(base: Context) : ContextWrapper(base) {
        val callerThreads: MutableList<Thread> = Collections.synchronizedList(mutableListOf())
        val offCallerAccess = CountDownLatch(1)
        lateinit var caller: Thread

        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val current = Thread.currentThread()
            if (current === caller) callerThreads += current else offCallerAccess.countDown()
            return super.getSharedPreferences(name, mode)
        }
    }

    @Test
    fun startupAndRunWritesNeverReadThePrefsFileOnTheCallingThread() {
        val context = RecordingContext(ApplicationProvider.getApplicationContext())
        context.caller = Thread.currentThread()

        AppExitReporter.reportPendingExits(context)
        AppExitReporter.recordRoute(context, "home")
        AppExitReporter.recordPlaybackStarted(context, "live", "exo", "surface")
        AppExitReporter.recordPlaybackStopped(context)

        assertEquals("prefs reads on the calling (main) thread", 0, context.callerThreads.size)
        assertTrue("the run is still recorded, off the calling thread", context.offCallerAccess.await(5, TimeUnit.SECONDS))
    }
}
