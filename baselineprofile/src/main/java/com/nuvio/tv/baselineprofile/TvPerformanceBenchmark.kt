package com.nuvio.tv.baselineprofile

import android.os.SystemClock
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

internal fun resolveBenchmarkTargetPackage(defaultPackage: String): String =
    InstrumentationRegistry.getArguments().getString("targetAppId")
        ?.takeIf { it.isNotBlank() }
        ?: defaultPackage

private val benchmarkTargetPackage: String
    get() = resolveBenchmarkTargetPackage("com.tuvora.tv.debug")

// Use a configured profile opening directly on Home, with the same populated
// catalog and cache state for each comparison. Run separately from profile generation.
@OptIn(androidx.benchmark.macro.ExperimentalMacrobenchmarkApi::class)
@RunWith(AndroidJUnit4::class)
class TvPerformanceBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun coldStartup() = startup(StartupMode.COLD)
    @Test fun warmStartup() = startup(StartupMode.WARM)
    @Test fun hotStartup() = startup(StartupMode.HOT)

    private fun startup(mode: StartupMode) = rule.measureRepeated(
        packageName = benchmarkTargetPackage,
        metrics = listOf(StartupTimingMetric()),
        iterations = 10,
        // Keep the installed profile and app data on older TVs. Use the same ART mode for both builds.
        compilationMode = CompilationMode.Ignore(),
        // Fire OS 7/8 may not deliver ProfileInstaller's DROP_SHADER_CACHE broadcast.
        // Measure a cold process with the device's existing shader and filesystem caches.
        startupMode = mode.takeUnless { it == StartupMode.COLD },
        setupBlock = {
            pressHome()
            if (mode == StartupMode.COLD) killProcess()
        }
    ) {
        startActivityAndWait()
        device.waitForIdle()
    }

    @Test fun horizontalScroll() = scroll(horizontal = true)
    @Test fun verticalScroll() = scroll(horizontal = false)

    @OptIn(androidx.benchmark.macro.ExperimentalMetricApi::class)
    private fun scroll(horizontal: Boolean) = rule.measureRepeated(
        packageName = benchmarkTargetPackage,
        metrics = listOf(FrameTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Last)),
        iterations = 10,
        compilationMode = CompilationMode.Ignore(),
        setupBlock = {
            pressHome()
            killProcess()
            startActivityAndWait()
            check(device.wait(Until.hasObject(By.pkg(benchmarkTargetPackage)), 15_000))
            // Some TV launchers expose no focused accessibility node for Compose.
            SystemClock.sleep(6_000)
            // Opt in only on a fixture with the intended default profile and no PIN.
            InstrumentationRegistry.getArguments().getString("profilePickerTitle")?.let { title ->
                val picker = By.textStartsWith(title)
                check(device.wait(Until.hasObject(picker), 5_000)) { "Profile picker missing" }
                device.pressDPadCenter()
                check(device.wait(Until.gone(picker), 5_000)) { "Profile not selected" }
                SystemClock.sleep(6_000)
            }
            device.waitForIdle()
        }
    ) {
        repeat(2) { pass ->
            repeat(if (horizontal) 10 else 5) {
                when {
                    horizontal && pass == 0 -> device.pressDPadRight()
                    horizontal -> device.pressDPadLeft()
                    pass == 0 -> device.pressDPadDown()
                    else -> device.pressDPadUp()
                }
                SystemClock.sleep(100)
            }
            device.waitForIdle()
        }
    }
}
