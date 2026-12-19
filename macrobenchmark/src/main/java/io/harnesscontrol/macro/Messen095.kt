package io.harnesscontrol.macro

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val PKG = "io.harnesscontrol.app"

/**
 * 0.9.5: start and scroll of the app, measured the same way for 0.9.4 and 0.9.5. Output: median, P90, P95, P99 of frameDurationCpuMs / frameOverrunMs and the start time.
 * The state of the app (logged in, a long chat as the last chat) is made before the run; `-Pandroid.testInstrumentationRunnerArguments.class=...Messen095#chatScroll` picks one test.
 * On an emulator without a graphics card the values are only good for comparing runs with each other (software rendering), not as absolute numbers.
 */
@RunWith(AndroidJUnit4::class)
class Messen095 {
    @get:Rule val rule = MacrobenchmarkRule()

    private fun start(mode: CompilationMode) = rule.measureRepeated(
        packageName = PKG, metrics = listOf(StartupTimingMetric(), FrameTimingMetric()), compilationMode = mode, iterations = 8, startupMode = StartupMode.COLD,
    ) { pressHome(); startActivityAndWait() }

    @Test fun startNoProfile() = start(CompilationMode.None())
    @Test fun startWithProfile() = start(CompilationMode.Partial(BaselineProfileMode.Require))

    /** Fling a long chat up and down: the list is the first scrollable thing on the screen when the last chat opens by itself. */
    @Test fun chatScroll() = rule.measureRepeated(
        packageName = PKG, metrics = listOf(FrameTimingMetric()), compilationMode = CompilationMode.Partial(BaselineProfileMode.Disable), iterations = 8, startupMode = StartupMode.WARM,
    ) {
        pressHome(); startActivityAndWait()
        device.waitForIdle()
        val list = device.findObject(By.scrollable(true)) ?: return@measureRepeated
        list.setGestureMargin(device.displayWidth / 5)
        repeat(4) { list.fling(Direction.DOWN); device.waitForIdle() }
        repeat(4) { list.fling(Direction.UP); device.waitForIdle() }
    }
}

/** Writes the baseline profile of the app's own code: `./gradlew :macrobenchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.harnesscontrol.macro.ProfilGenerator095`, the file is pulled by hand (see README-lauf.txt). */
@RunWith(AndroidJUnit4::class)
class ProfilGenerator095 {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun generate() = rule.collect(packageName = PKG, includeInStartupProfile = true) {
        pressHome(); startActivityAndWait()
        device.waitForIdle()
        device.findObject(By.scrollable(true))?.let { l -> l.fling(Direction.DOWN); device.waitForIdle(); l.fling(Direction.UP); device.waitForIdle() }
    }
}
