package com.techflyers.compose.file.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Repeatable frame timing, memory, and trace-slice benchmarks for cold startup traces,
 * Home/Apps tabs, and FilesList scrolling (including /sdcard/PrismPerfCorpus folders when present).
 *
 * Run on a physical device:
 * `./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.techflyers.compose.file.baselineprofile.FilesListBenchmarks`
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
class FilesListBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    private val targetPkg: String
        get() = InstrumentationRegistry.getArguments().getString("targetAppId")
            ?: throw IllegalStateException("targetAppId instrumentation arg missing")

    @Test
    fun coldStartupTraceSlices() = rule.measureRepeated(
        packageName = targetPkg,
        metrics = listOf(
            StartupTimingMetric(),
            TraceSectionMetric("prism.app.onCreate", TraceSectionMetric.Mode.Sum),
            TraceSectionMetric("prism.prefs.snapshot.wait", TraceSectionMetric.Mode.Sum),
            TraceSectionMetric("prism.startup.storageDevices", TraceSectionMetric.Mode.Sum),
            TraceSectionMetric("prism.startup.recentIndex", TraceSectionMetric.Mode.Sum)
        ),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.COLD,
        iterations = 3,
        setupBlock = {
            pressHome()
        },
        measureBlock = {
            startActivityAndWait()
            device.waitForIdle()
        }
    )

    @Test
    fun homeAndAppsTabScroll() = rule.measureRepeated(
        packageName = targetPkg,
        metrics = listOf(
            FrameTimingMetric(),
            MemoryUsageMetric(MemoryUsageMetric.Mode.Last),
            TraceSectionMetric("prism.apps.getInstalledApps", TraceSectionMetric.Mode.Sum)
        ),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.WARM,
        iterations = 5,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()
        },
        measureBlock = {
            // Scroll Home tab using coordinate swipes to avoid StaleObjectException or horizontal Recent row match.
            val cx = device.displayWidth / 2
            device.swipe(cx, (device.displayHeight * 0.78f).toInt(), cx, (device.displayHeight * 0.25f).toInt(), 12)
            device.waitForIdle()
            device.swipe(cx, (device.displayHeight * 0.30f).toInt(), cx, (device.displayHeight * 0.80f).toInt(), 12)
            device.waitForIdle()

            // Open Apps tab if visible
            device.wait(Until.findObject(By.text("Apps")), 3_000L)?.let { apps ->
                apps.click()
                device.waitForIdle()
                Thread.sleep(1_500L)
                device.swipe(cx, (device.displayHeight * 0.78f).toInt(), cx, (device.displayHeight * 0.25f).toInt(), 12)
                device.waitForIdle()
                device.swipe(cx, (device.displayHeight * 0.30f).toInt(), cx, (device.displayHeight * 0.80f).toInt(), 12)
                device.waitForIdle()
                device.pressBack()
                device.waitForIdle()
            }
        }
    )

    @Test
    fun filesListCorpusScroll() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val corpusPath = "/sdcard/PrismPerfCorpus/dirs/large_5000"
        val hasCorpus = device.executeShellCommand("ls -d $corpusPath").trim() == corpusPath
        assumeTrue("Corpus folder $corpusPath not present on device", hasCorpus)

        rule.measureRepeated(
            packageName = targetPkg,
            metrics = listOf(
                FrameTimingMetric(),
                MemoryUsageMetric(MemoryUsageMetric.Mode.Max),
                TraceSectionMetric("prism.magika.loadModel", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("prism.magika.detect", TraceSectionMetric.Mode.Sum)
            ),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.waitForIdle()
            },
            measureBlock = {
                val cx = this.device.displayWidth / 2
                val yDownStart = (this.device.displayHeight * 0.78f).toInt()
                val yDownEnd = (this.device.displayHeight * 0.28f).toInt()
                val yStepStart = (this.device.displayHeight * 0.68f).toInt()
                val yStepEnd = (this.device.displayHeight * 0.42f).toInt()
                val yUpStart = (this.device.displayHeight * 0.30f).toInt()
                val yUpEnd = (this.device.displayHeight * 0.80f).toInt()

                // With StartupMode.WARM the App singleton retains tabs across iterations; return to Home or reuse FilesTab.
                if (this.device.findObject(By.text("Internal Storage")) == null) {
                    this.device.wait(Until.findObject(By.text("Home")), 2_000L)?.click()
                    this.device.waitForIdle()
                }
                this.device.wait(Until.findObject(By.text("Internal Storage")), 3_000L)?.click()
                this.device.waitForIdle()
                if (this.device.findObject(By.text("PrismPerfCorpus")) == null &&
                    this.device.findObject(By.text("Android")) == null
                ) {
                    this.device.wait(Until.findObject(By.text("Home")), 2_000L)?.click()
                    this.device.waitForIdle()
                    this.device.wait(Until.findObject(By.text("Internal Storage")), 3_000L)?.click()
                    this.device.waitForIdle()
                }
                Thread.sleep(600L)

                var corpus = this.device.findObject(By.textContains("PrismPerfCorpus"))
                var tries = 0
                while (corpus == null && tries < 12) {
                    this.device.swipe(cx, yStepStart, cx, yStepEnd, 24)
                    this.device.waitForIdle()
                    corpus = this.device.findObject(By.textContains("PrismPerfCorpus"))
                    tries++
                }
                if (corpus == null) {
                    tries = 0
                    while (corpus == null && tries < 12) {
                        this.device.swipe(cx, yStepEnd, cx, yStepStart, 24)
                        this.device.waitForIdle()
                        corpus = this.device.findObject(By.textContains("PrismPerfCorpus"))
                        tries++
                    }
                }
                checkNotNull(corpus) { "Could not find PrismPerfCorpus in Internal Storage" }
                corpus.click()
                this.device.waitForIdle()
                this.device.wait(Until.findObject(By.text("dirs")), 3_000L)?.click()
                this.device.waitForIdle()
                this.device.wait(Until.findObject(By.text("large_5000")), 3_000L)?.click()
                this.device.waitForIdle()
                Thread.sleep(1_000L)
                repeat(3) {
                    this.device.swipe(cx, yDownStart, cx, yDownEnd, 10)
                    this.device.waitForIdle()
                }
                this.device.swipe(cx, yUpStart, cx, yUpEnd, 10)
                this.device.waitForIdle()
            }
        )
    }
}
