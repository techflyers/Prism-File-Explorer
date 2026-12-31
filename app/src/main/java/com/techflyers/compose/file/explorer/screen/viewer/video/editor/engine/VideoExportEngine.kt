package com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportFormat
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportQualityPreset
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportResolution
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportState
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoClip
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoProjectSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.pow

/**
 * Hardware-accelerated video export engine powered by AndroidX Media3 Transformer.
 * Supports:
 *  - Multi-clip concatenation & photo-to-video sequences
 *  - Concurrent background audio track mixing
 *  - Fast lossless trim optimization when no re-encoding effects are applied
 *  - Per-clip speed, pitch, volume, fade-in/out, 2-band EQ
 *  - Per-clip crop, rotation, straighten, horizontal/vertical flip
 *  - Single-pass GPU color grading, 12 filter presets, and stylized FX
 *  - Timed text titles, emoji stickers, and PNG/JPG watermarks
 *  - H.264, H.265/HEVC, Audio-Only M4A, Animated GIF, and PNG frame capture
 */
@OptIn(UnstableApi::class)
class VideoExportEngine(private val context: Context) {

    private var activeTransformer: Transformer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var progressRunnable: Runnable? = null

    fun buildClipVideoEffects(clip: VideoClip): List<Effect> {
        val effects = mutableListOf<Effect>()

        // 1. Speed change effect (video PTS scaling)
        if (abs(clip.speed - 1f) > 0.01f && !clip.isImage) {
            effects.add(SpeedChangeEffect(clip.speed.coerceIn(0.25f, 4.0f)))
        }

        // 2. Geometry: Crop (normalized [0..1] -> Media3 NDC [-1..1])
        if (!clip.cropBounds.isFullFrame) {
            val ndcLeft = (clip.cropBounds.left * 2f - 1f).coerceIn(-1f, 0.95f)
            val ndcRight = (clip.cropBounds.right * 2f - 1f).coerceIn(ndcLeft + 0.05f, 1f)
            // Media3 Crop NDC has +1 at top and -1 at bottom
            val ndcTop = (1f - clip.cropBounds.top * 2f).coerceIn(-0.95f, 1f)
            val ndcBottom = (1f - clip.cropBounds.bottom * 2f).coerceIn(-1f, ndcTop - 0.05f)
            effects.add(Crop(ndcLeft, ndcRight, ndcBottom, ndcTop))
        }

        // 3. Geometry: Flip + Rotation + Straighten
        val totalRotation = -(clip.rotationDegrees + clip.straightenDegrees)
        if (totalRotation != 0f || clip.flipHorizontal || clip.flipVertical) {
            val scaleX = if (clip.flipHorizontal) -1f else 1f
            val scaleY = if (clip.flipVertical) -1f else 1f
            effects.add(
                ScaleAndRotateTransformation.Builder()
                    .setScale(scaleX, scaleY)
                    .setRotationDegrees(totalRotation)
                    .build()
            )
        }

        // 4. Single-pass GPU Color Grading + Filter Preset + Stylized FX
        val glEffect = GlColorAndFxEffect(
            colorGrading = clip.colorGrading,
            filterPreset = clip.filterPreset,
            filterIntensity = clip.filterIntensity,
            stylizedEffect = clip.stylizedEffect
        )
        if (!glEffect.isNoOp(clip.width, clip.height)) {
            effects.add(glEffect)
        }

        return effects
    }

    private fun buildClipAudioProcessors(clip: VideoClip): List<AudioProcessor> {
        val processors = mutableListOf<AudioProcessor>()

        // Speed & Pitch via SonicAudioProcessor
        val hasSpeed = abs(clip.speed - 1f) > 0.01f
        val hasPitch = abs(clip.audioConfig.pitchSemitones) > 0.05f
        if (hasSpeed || hasPitch) {
            val sonic = SonicAudioProcessor()
            val speedFactor = clip.speed.coerceIn(0.25f, 4.0f)
            val pitchFromSemitones = 2.0.pow(clip.audioConfig.pitchSemitones / 12.0).toFloat()
            val pitchFactor = if (clip.preservePitch) {
                pitchFromSemitones
            } else {
                speedFactor * pitchFromSemitones
            }.coerceIn(0.25f, 4.0f)
            sonic.setSpeed(speedFactor)
            sonic.setPitch(pitchFactor)
            processors.add(sonic)
        }

        // Volume, Mute, Fade In/Out, 2-Band EQ
        val ac = clip.audioConfig
        if (!ac.isIdentity) {
            processors.add(
                ProAudioEffectsProcessor(
                    volume = ac.volume,
                    isMuted = ac.isMuted,
                    totalDurationMs = clip.effectiveDurationMs,
                    fadeInMs = ac.fadeInMs,
                    fadeOutMs = ac.fadeOutMs,
                    bassGainDb = ac.bassGainDb,
                    trebleGainDb = ac.trebleGainDb
                )
            )
        }

        return processors
    }

    fun startExport(
        project: VideoProjectSnapshot,
        config: ExportConfig,
        outputFile: File,
        onStateChanged: (ExportState) -> Unit
    ) {
        cancel()
        val startTimeMs = System.currentTimeMillis()
        onStateChanged(ExportState.Exporting(0, "Preparing pipeline…", 0L))

        val isAudioOnly = config.format == ExportFormat.AUDIO_M4A
        val hasOverlays = !isAudioOnly && (project.textOverlays.isNotEmpty() || project.stickerOverlays.isNotEmpty())
        val isTrimOnlyFastPath = config.qualityPreset == ExportQualityPreset.FAST_TRIM &&
            !isAudioOnly &&
            project.clips.size == 1 &&
            project.audioTracks.isEmpty() &&
            !hasOverlays &&
            !project.clips.first().hasVisualEffects &&
            abs(project.clips.first().speed - 1f) <= 0.01f &&
            project.clips.first().audioConfig.isIdentity &&
            config.resolution == ExportResolution.ORIGINAL &&
            config.targetFps == 0 &&
            !config.removeAudio

        val videoEditedItems = project.clips.map { clip ->
            val mediaItemBuilder = MediaItem.Builder().setUri(clip.uri)
            if (clip.isImage) {
                mediaItemBuilder.setImageDurationMs(clip.effectiveDurationMs)
            } else if (clip.trimStartMs > 0L || clip.trimEndMs < clip.sourceDurationMs) {
                mediaItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 100L))
                        .build()
                )
            }

            val videoEffects = if (isAudioOnly) emptyList() else buildClipVideoEffects(clip)
            val audioProcessors = if (config.removeAudio || clip.isImage) {
                emptyList()
            } else {
                buildClipAudioProcessors(clip)
            }

            EditedMediaItem.Builder(mediaItemBuilder.build())
                .setRemoveVideo(isAudioOnly)
                .setRemoveAudio(config.removeAudio || clip.audioConfig.isMuted || clip.isImage)
                .apply {
                    if (clip.isImage) {
                        setFrameRate(if (config.targetFps > 0) config.targetFps else 30)
                    }
                    if (videoEffects.isNotEmpty() || audioProcessors.isNotEmpty()) {
                        setEffects(Effects(audioProcessors, videoEffects))
                    }
                }
                .build()
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence.Builder(videoEditedItems).build())

        // Secondary Audio Tracks (background music / voiceover)
        if (!config.removeAudio && project.audioTracks.isNotEmpty()) {
            val totalProjectMs = project.totalDurationMs
            project.audioTracks.forEach { track ->
                val trackDur = (track.trimEndMs - track.trimStartMs).coerceAtLeast(500L)
                val repeatCount = if (track.loopToFill && trackDur < totalProjectMs) {
                    ((totalProjectMs + trackDur - 1) / trackDur).toInt().coerceIn(1, 20)
                } else {
                    1
                }
                val audioItems = (0 until repeatCount).map { idx ->
                    val remaining = (totalProjectMs - idx * trackDur).coerceAtLeast(200L)
                    val segEnd = (track.trimStartMs + minOf(trackDur, remaining))
                        .coerceAtMost(track.sourceDurationMs)
                    val item = MediaItem.Builder()
                        .setUri(track.uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(track.trimStartMs.coerceAtLeast(0L))
                                .setEndPositionMs(segEnd.coerceAtLeast(track.trimStartMs + 100L))
                                .build()
                        )
                        .build()
                    val proc = ProAudioEffectsProcessor(
                        volume = track.volume,
                        isMuted = false,
                        totalDurationMs = segEnd - track.trimStartMs,
                        fadeInMs = if (idx == 0) track.fadeInMs else 0L,
                        fadeOutMs = if (idx == repeatCount - 1) track.fadeOutMs else 0L
                    )
                    EditedMediaItem.Builder(item)
                        .setRemoveVideo(true)
                        .setEffects(Effects(listOf(proc), emptyList()))
                        .build()
                }
                sequences.add(EditedMediaItemSequence.Builder(audioItems).build())
            }
        }

        // Composition-level effects: Resolution scaling, Target FPS, Timed Text & Watermark Overlays
        val compositionVideoEffects = mutableListOf<Effect>()
        if (!isAudioOnly) {
            if (config.resolution != ExportResolution.ORIGINAL) {
                compositionVideoEffects.add(Presentation.createForHeight(config.resolution.maxHeight))
            }
            if (config.targetFps > 0) {
                compositionVideoEffects.add(
                    FrameDropEffect.createDefaultFrameDropEffect(config.targetFps.toFloat())
                )
            }
            OverlayBitmapRenderer.buildOverlayEffect(
                textOverlays = project.textOverlays,
                stickerOverlays = project.stickerOverlays
            )?.let { compositionVideoEffects.add(it) }
        }

        val composition = Composition.Builder(sequences)
            .apply {
                if (compositionVideoEffects.isNotEmpty()) {
                    setEffects(Effects(emptyList(), compositionVideoEffects))
                }
            }
            .build()

        val transformerBuilder = Transformer.Builder(context)
            .setMuxerFactory(InAppMp4Muxer.Factory())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopProgressPolling()
                    activeTransformer = null
                    val elapsed = System.currentTimeMillis() - startTimeMs
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(outputFile.absolutePath),
                        arrayOf(config.format.mimeType),
                        null
                    )
                    com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(outputFile)
                    onStateChanged(
                        ExportState.Success(
                            outputPath = outputFile.absolutePath,
                            fileSizeBytes = outputFile.length(),
                            elapsedMs = elapsed
                        )
                    )
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    stopProgressPolling()
                    activeTransformer = null
                    runCatching { if (outputFile.exists()) outputFile.delete() }
                    onStateChanged(
                        ExportState.Error(
                            exportException.localizedMessage
                                ?: "Export failed (code ${exportException.errorCode})"
                        )
                    )
                }
            })

        if (isAudioOnly) {
            transformerBuilder.setAudioMimeType(MimeTypes.AUDIO_AAC)
        } else {
            val videoMime = when (config.format) {
                ExportFormat.MP4_H265 -> MimeTypes.VIDEO_H265
                else -> MimeTypes.VIDEO_H264
            }
            transformerBuilder.setVideoMimeType(videoMime)
            if (!config.removeAudio) {
                transformerBuilder.setAudioMimeType(MimeTypes.AUDIO_AAC)
            }
            if (isTrimOnlyFastPath) {
                transformerBuilder.experimentalSetTrimOptimizationEnabled(true)
            } else if (config.qualityPreset != ExportQualityPreset.FAST_TRIM) {
                val encoderSettings = VideoEncoderSettings.Builder()
                    .setBitrate(config.effectiveBitrateBps)
                    .build()
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(encoderSettings)
                    .setEnableFallback(true)
                    .build()
                transformerBuilder.setEncoderFactory(encoderFactory)
            }
        }

        val transformer = transformerBuilder.build()
        activeTransformer = transformer

        try {
            if (outputFile.exists()) outputFile.delete()
            transformer.start(composition, outputFile.absolutePath)
            startProgressPolling(transformer, startTimeMs, isTrimOnlyFastPath, onStateChanged)
        } catch (e: Exception) {
            activeTransformer = null
            onStateChanged(ExportState.Error(e.localizedMessage ?: "Failed to start export"))
        }
    }

    private fun startProgressPolling(
        transformer: Transformer,
        startTimeMs: Long,
        isFastTrim: Boolean,
        onStateChanged: (ExportState) -> Unit
    ) {
        stopProgressPolling()
        val holder = ProgressHolder()
        val statusLabel = if (isFastTrim) "Fast-trimming video…" else "Rendering & encoding…"
        val runnable = object : Runnable {
            override fun run() {
                if (activeTransformer !== transformer) return
                val state = transformer.getProgress(holder)
                val elapsed = System.currentTimeMillis() - startTimeMs
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onStateChanged(
                        ExportState.Exporting(
                            progressPercent = holder.progress.coerceIn(0, 99),
                            statusText = statusLabel,
                            elapsedMs = elapsed
                        )
                    )
                } else if (state == Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY) {
                    onStateChanged(
                        ExportState.Exporting(
                            progressPercent = 0,
                            statusText = "Initializing hardware encoder…",
                            elapsedMs = elapsed
                        )
                    )
                }
                mainHandler.postDelayed(this, 180L)
            }
        }
        progressRunnable = runnable
        mainHandler.postDelayed(runnable, 180L)
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    fun cancel() {
        stopProgressPolling()
        runCatching { activeTransformer?.cancel() }
        activeTransformer = null
    }

    companion object {
        /**
         * Captures a lossless PNG still frame from the given clip at [positionMs].
         */
        suspend fun captureFrameToPng(
            context: Context,
            clip: VideoClip,
            positionMs: Long,
            outputDir: File
        ): File = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                if (!clip.filePath.isNullOrBlank() && File(clip.filePath).exists()) {
                    retriever.setDataSource(clip.filePath)
                } else {
                    retriever.setDataSource(context, clip.uri)
                }
                val frame = retriever.getFrameAtTime(
                    positionMs.coerceAtLeast(0L) * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST
                ) ?: error("Could not extract frame at ${positionMs}ms")

                if (!outputDir.exists()) outputDir.mkdirs()
                val base = clip.displayName.substringBeforeLast('.').ifBlank { "frame" }
                val outFile = File(outputDir, "${base}_frame_${System.currentTimeMillis()}.png")
                FileOutputStream(outFile).use { fos ->
                    frame.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                frame.recycle()
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outFile.absolutePath),
                    arrayOf("image/png"),
                    null
                )
                com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(outFile)
                outFile
            } finally {
                runCatching { retriever.release() }
            }
        }

        /**
         * Estimates exported file size in megabytes for display in the Export UI.
         */
        fun estimateFileSizeMb(totalDurationMs: Long, config: ExportConfig): Float {
            val seconds = (totalDurationMs / 1000f).coerceAtLeast(0.5f)
            return when (config.format) {
                ExportFormat.AUDIO_M4A -> (seconds * 192_000f) / 8f / (1024f * 1024f)
                ExportFormat.GIF -> {
                    val frames = (seconds * config.gifFps).coerceAtMost(300f)
                    (frames * 32f) / 1024f
                }
                else -> {
                    val videoBps = if (config.qualityPreset == ExportQualityPreset.FAST_TRIM) {
                        8_000_000f
                    } else {
                        config.effectiveBitrateBps.toFloat()
                    }
                    val audioBps = if (config.removeAudio) 0f else 128_000f
                    (seconds * (videoBps + audioBps)) / 8f / (1024f * 1024f)
                }
            }
        }
    }
}
