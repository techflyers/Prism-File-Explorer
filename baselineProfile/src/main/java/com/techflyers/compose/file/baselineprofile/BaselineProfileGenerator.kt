package com.techflyers.compose.file.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * Generates the baseline and startup profiles.
 *
 * [startup] covers launch only and feeds the startup profile (DEX layout).
 * [journeys] browses folders, switches tabs and opens viewers; it feeds only the baseline profile.
 * Every journey step is skipped when its element is missing, so devices with different files still pass.
 *
 * Run with: `./gradlew :app:generateReleaseBaselineProfile` (API 33+ or rooted API 28+).
 **/
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    private val packageName: String =
        InstrumentationRegistry.getArguments().getString("targetAppId")
            ?: throw Exception("targetAppId not passed as instrumentation runner arg")

    @Test
    fun startup() = rule.collect(packageName = packageName, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        device.waitForIdle()
    }

    @Test
    fun journeys() = rule.collect(packageName = packageName, includeInStartupProfile = false) {
        pressHome()
        startActivityAndWait()
        device.waitForIdle()

        // Home -> Internal Storage -> a folder that usually has many files.
        clickIfPresent(By.text("Internal Storage"))
        val folder = listOf("DCIM", "Download", "Pictures", "Documents")
            .firstOrNull { clickIfPresent(By.text(it)) }
        scrollList()

        // Open an image, then a PDF, in the built-in viewers.
        var depth = if (folder != null) 1 else 0
        if (!openFile(By.text(IMAGE)) && clickIfPresent(By.text("Camera"))) {
            depth++
            openFile(By.text(IMAGE))
        }
        repeat(depth) { device.pressBack(); device.waitForIdle() }
        if (clickIfPresent(By.text("Download")) || clickIfPresent(By.text("Documents"))) {
            scrollList()
            openFile(By.text(PDF))
        }

        // Switch to the Home tab and back to the files tab.
        if (clickIfPresent(By.text("Home"))) {
            folder?.let { clickIfPresent(By.text(it)) }
        }
    }

    private fun MacrobenchmarkScope.find(selector: BySelector): UiObject2? =
        device.wait(Until.findObject(selector), TIMEOUT_MS)

    private fun MacrobenchmarkScope.clickIfPresent(selector: BySelector): Boolean {
        val obj = find(selector) ?: return false
        runCatching { obj.click() }.onFailure { return false }
        device.waitForIdle()
        return true
    }

    private fun MacrobenchmarkScope.openFile(selector: BySelector): Boolean {
        if (!clickIfPresent(selector)) return false
        device.waitForIdle(VIEWER_WAIT_MS)
        device.pressBack()
        device.waitForIdle()
        return true
    }

    private fun MacrobenchmarkScope.scrollList() {
        val list = find(By.scrollable(true)) ?: return
        runCatching {
            list.setGestureMargin(device.displayWidth / 5)
            repeat(3) { list.fling(Direction.DOWN) }
            list.fling(Direction.UP)
        }
        device.waitForIdle()
    }

    private companion object {
        const val TIMEOUT_MS = 3_000L
        const val VIEWER_WAIT_MS = 2_000L
        val IMAGE: Pattern = Pattern.compile("(?i).+\\.(jpe?g|png|webp)")
        val PDF: Pattern = Pattern.compile("(?i).+\\.pdf")
    }
}
