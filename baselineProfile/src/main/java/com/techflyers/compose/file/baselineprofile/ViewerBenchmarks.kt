package com.techflyers.compose.file.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated VIEW-intent viewer benchmarks covering heavy formats in /sdcard/PrismPerfCorpus/.
 * Marks tests as skipped (via JUnit Assume) if the corpus file is absent on device.
 * Uses the manifest namespace package for class resolution so suffixed variants (.play/.fdroid/.debug) work.
 * Launches viewers via shell `am start -W` to avoid API 24+ FileUriExposedException for file:// corpus URIs.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
class ViewerBenchmarks {

    companion object {
        private const val APP_NAMESPACE = "com.techflyers.compose.file.explorer"
    }

    @get:Rule
    val rule = MacrobenchmarkRule()

    private val targetPkg: String
        get() = InstrumentationRegistry.getArguments().getString("targetAppId")
            ?: throw IllegalStateException("targetAppId instrumentation arg missing")

    private fun benchmarkViewer(
        relativePath: String,
        mime: String,
        activityClass: String
    ) {
        val fullPath = "/sdcard/PrismPerfCorpus/$relativePath"
        val uiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val exists = uiDevice.executeShellCommand("ls -1 $fullPath").trim() == fullPath
        assumeTrue("Corpus file missing on device: $fullPath", exists)

        val traceName = "prism.viewer.${activityClass.substringAfterLast('.')}.onReady"
        val component = "$targetPkg/$APP_NAMESPACE$activityClass"
        rule.measureRepeated(
            packageName = targetPkg,
            metrics = listOf(
                FrameTimingMetric(),
                MemoryUsageMetric(MemoryUsageMetric.Mode.Max),
                TraceSectionMetric(traceName, TraceSectionMetric.Mode.Sum)
            ),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                pressHome()
            },
            measureBlock = {
                device.executeShellCommand(
                    "am start -W -a android.intent.action.VIEW -d file://$fullPath -t $mime -n $component"
                )
                device.waitForIdle()
                device.swipe(
                    device.displayWidth / 2,
                    (device.displayHeight * 0.7f).toInt(),
                    device.displayWidth / 2,
                    (device.displayHeight * 0.3f).toInt(),
                    20
                )
                device.waitForIdle()
                device.pressBack()
                device.waitForIdle()
            }
        )
    }

    @Test
    fun image50mp() = benchmarkViewer(
        "images/photo_50mp.jpg",
        "image/jpeg",
        ".screen.viewer.image.ImageViewerActivity"
    )

    @Test
    fun pdf200p() = benchmarkViewer(
        "documents/large_200p.pdf",
        "application/pdf",
        ".screen.viewer.pdf.PdfViewerActivity"
    )

    @Test
    fun spreadsheetXlsx50k() = benchmarkViewer(
        "spreadsheets/styled_50k.xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        ".screen.viewer.spreadsheet.SpreadsheetViewerActivity"
    )

    @Test
    fun markdownHeavy() = benchmarkViewer(
        "books/sample_heavy.md",
        "text/markdown",
        ".screen.viewer.markdown.MarkdownViewerActivity"
    )

    @Test
    fun modelGlbHeavy() = benchmarkViewer(
        "models/heavy_mesh.glb",
        "model/gltf-binary",
        ".screen.viewer.model3d.ModelViewerActivity"
    )
}
