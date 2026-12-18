package com.techflyers.compose.file.explorer.screen.viewer.video.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoFrameProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.PlaybackVideoGraphWrapper
import androidx.media3.exoplayer.video.VideoFrameReleaseControl
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine.GifExporter
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine.LivePreviewGlEffect
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine.LivePreviewRenderParams
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine.VideoExportEngine
import java.util.concurrent.atomic.AtomicReference
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.AspectRatioPreset
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.AudioEffectConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.AudioTrackItem
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ColorGradingConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.CropBounds
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.EditorToolTab
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportFormat
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportState
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.StickerOverlayItem
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.StylizedEffectConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.TextOverlayItem
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoClip
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoFilterPreset
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoProjectSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.pow

data class VideoEditorUiState(
    val project: VideoProjectSnapshot = VideoProjectSnapshot(),
    val activeTab: EditorToolTab = EditorToolTab.CLIPS,
    val isPlaying: Boolean = false,
    val playheadMs: Long = 0L,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val thumbnailsByClipId: Map<String, List<Bitmap>> = emptyMap(),
    val selectedTextOverlayId: String? = null,
    val selectedStickerOverlayId: String? = null,
    val exportConfig: ExportConfig = ExportConfig(),
    val exportState: ExportState = ExportState.Idle,
    val isLoadingInitialClip: Boolean = true,
    val statusBanner: String? = null
)

@OptIn(UnstableApi::class)
class VideoEditorController(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val exportEngine = VideoExportEngine(context)

    private val undoStack = ArrayDeque<VideoProjectSnapshot>()
    private val redoStack = ArrayDeque<VideoProjectSnapshot>()
    private val maxHistory = 40

    private val _uiState = MutableStateFlow(VideoEditorUiState())
    val uiState: StateFlow<VideoEditorUiState> = _uiState.asStateFlow()

    private val livePreviewParams = AtomicReference(LivePreviewRenderParams())
    private val livePreviewEffect = LivePreviewGlEffect { livePreviewParams.get() }

    private val renderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildVideoRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: Handler,
            eventListener: VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long,
            out: ArrayList<Renderer>
        ) {
            val startIndex = out.size
            super.buildVideoRenderers(
                context,
                extensionRendererMode,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                allowedVideoJoiningTimeMs,
                out
            )
            // Use a replayable frame cache so paused slider/filter/crop edits redraw cleanly via REDRAW.
            if (startIndex < out.size && out[startIndex]::class.java == MediaCodecVideoRenderer::class.java) {
                val builder = MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(codecAdapterFactory)
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                out[startIndex] = object : MediaCodecVideoRenderer(builder) {
                    override fun createPlaybackVideoGraphWrapper(
                        context: Context,
                        videoFrameReleaseControl: VideoFrameReleaseControl
                    ): PlaybackVideoGraphWrapper {
                        return PlaybackVideoGraphWrapper.Builder(context, videoFrameReleaseControl)
                            .setEnablePlaylistMode(true)
                            .setEnableReplayableCache(true)
                            .setClock(clock)
                            .build()
                    }
                }
            }
        }
    }

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context, renderersFactory).build().apply {
        repeatMode = Player.REPEAT_MODE_ALL
        setVideoEffects(listOf(livePreviewEffect))
        addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e("VideoEditor", "Playback error: ${error.errorCodeName}", error)
                showBanner("Playback error: ${error.errorCodeName}")
            }
        })
    }

    private var playheadJob: Job? = null
    private var exportJob: Job? = null
    private var lastLoadedClipSignature: String? = null

    init {
        startPlayheadTicker()
    }

    private fun startPlayheadTicker() {
        playheadJob?.cancel()
        playheadJob = scope.launch {
            while (isActive) {
                if (exoPlayer.isPlaying) {
                    val clip = _uiState.value.project.selectedClip
                    if (clip != null) {
                        val offset = _uiState.value.project.clipStartOffsetMs(clip.id)
                        val relPos = (exoPlayer.currentPosition - clip.trimStartMs).coerceAtLeast(0L)
                        val scaled = (relPos / clip.speed.coerceIn(0.25f, 4.0f)).toLong()
                        val timelinePos = (offset + scaled).coerceIn(0L, _uiState.value.project.totalDurationMs)
                        _uiState.update { it.copy(playheadMs = timelinePos) }
                    }
                }
                delay(40L)
            }
        }
    }

    fun loadInitialVideo(uri: Uri, filePath: String?) {
        scope.launch {
            _uiState.update { it.copy(isLoadingInitialClip = true) }
            val clip = probeClip(uri, filePath, isImage = false)
            val parentDir = filePath?.let { File(it).parentFile?.absolutePath }
                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).absolutePath
            val baseName = clip.displayName.substringBeforeLast('.').ifBlank { "prism_video" } + "_edited"
            val snapshot = VideoProjectSnapshot(
                clips = listOf(clip),
                selectedClipId = clip.id
            )
            undoStack.clear()
            redoStack.clear()
            _uiState.update {
                it.copy(
                    project = snapshot,
                    isLoadingInitialClip = false,
                    exportConfig = it.exportConfig.copy(
                        outputFileName = baseName,
                        outputDirPath = parentDir
                    )
                )
            }
            syncPreviewPlayer(forceReloadMedia = true)
            extractThumbnailsAsync(clip)
        }
    }

    private suspend fun probeClip(uri: Uri, filePath: String?, isImage: Boolean): VideoClip =
        withContext(Dispatchers.IO) {
            val file = filePath?.let { File(it) }?.takeIf { it.exists() }
            val displayName = file?.name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Media"
            if (isImage) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                if (file != null) {
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                }
                return@withContext VideoClip(
                    uri = uri,
                    filePath = file?.absolutePath,
                    displayName = displayName,
                    isImage = true,
                    sourceDurationMs = 4000L,
                    trimStartMs = 0L,
                    trimEndMs = 4000L,
                    width = opts.outWidth.takeIf { it > 0 } ?: 1920,
                    height = opts.outHeight.takeIf { it > 0 } ?: 1080
                )
            }

            val retriever = MediaMetadataRetriever()
            var durationMs = 5000L
            var width = 1920
            var height = 1080
            try {
                if (file != null) {
                    retriever.setDataSource(file.absolutePath)
                } else {
                    retriever.setDataSource(context, uri)
                }
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(200L) ?: 5000L
                val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 1920
                val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 1080
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                if (rot == 90 || rot == 270) {
                    width = rawH
                    height = rawW
                } else {
                    width = rawW
                    height = rawH
                }
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            VideoClip(
                uri = uri,
                filePath = file?.absolutePath,
                displayName = displayName,
                isImage = false,
                sourceDurationMs = durationMs,
                trimStartMs = 0L,
                trimEndMs = durationMs,
                width = width,
                height = height
            )
        }

    private fun extractThumbnailsAsync(clip: VideoClip) {
        if (_uiState.value.thumbnailsByClipId.containsKey(clip.id)) return
        scope.launch(Dispatchers.IO) {
            val thumbs = mutableListOf<Bitmap>()
            if (clip.isImage) {
                val bmp = clip.filePath?.let { path ->
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    BitmapFactory.decodeFile(path, opts)
                }
                if (bmp != null) thumbs.add(bmp)
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    if (!clip.filePath.isNullOrBlank() && File(clip.filePath).exists()) {
                        retriever.setDataSource(clip.filePath)
                    } else {
                        retriever.setDataSource(context, clip.uri)
                    }
                    val count = 8
                    val step = (clip.sourceDurationMs / count).coerceAtLeast(100L)
                    for (i in 0 until count) {
                        val tUs = (i * step) * 1000L
                        val frame = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (frame != null) {
                            val scaled = Bitmap.createScaledBitmap(frame, 120, 68, true)
                            if (scaled !== frame) frame.recycle()
                            thumbs.add(scaled)
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { retriever.release() }
                }
            }
            if (thumbs.isNotEmpty()) {
                _uiState.update { state ->
                    state.copy(thumbnailsByClipId = state.thumbnailsByClipId + (clip.id to thumbs))
                }
            }
        }
    }

    private fun commitProjectMutation(
        recordUndo: Boolean = true,
        reloadMedia: Boolean = false,
        updateEffects: Boolean = true,
        transform: (VideoProjectSnapshot) -> VideoProjectSnapshot
    ) {
        val current = _uiState.value.project
        val next = transform(current)
        if (next == current) return
        if (recordUndo) {
            undoStack.addLast(current)
            while (undoStack.size > maxHistory) undoStack.removeFirst()
            redoStack.clear()
        }
        _uiState.update {
            it.copy(
                project = next,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        if (reloadMedia || updateEffects) {
            syncPreviewPlayer(forceReloadMedia = reloadMedia)
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.project)
        _uiState.update {
            it.copy(
                project = prev,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        syncPreviewPlayer(forceReloadMedia = true)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.project)
        _uiState.update {
            it.copy(
                project = next,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        syncPreviewPlayer(forceReloadMedia = true)
    }

    fun selectTab(tab: EditorToolTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectClip(clipId: String) {
        commitProjectMutation(recordUndo = false, reloadMedia = true) { proj ->
            proj.copy(selectedClipId = clipId)
        }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
    }

    fun seekToTimelineMs(timelineMs: Long) {
        val proj = _uiState.value.project
        val clamped = timelineMs.coerceIn(0L, proj.totalDurationMs)
        _uiState.update { it.copy(playheadMs = clamped) }

        var acc = 0L
        for (clip in proj.clips) {
            val end = acc + clip.effectiveDurationMs
            if (clamped <= end || clip.id == proj.clips.last().id) {
                val clipChanged = proj.selectedClipId != clip.id
                if (clipChanged) {
                    _uiState.update { it.copy(project = it.project.copy(selectedClipId = clip.id)) }
                    syncPreviewPlayer(forceReloadMedia = true)
                }
                val relEffective = (clamped - acc).coerceAtLeast(0L)
                val sourcePos = (clip.trimStartMs + (relEffective * clip.speed).toLong())
                    .coerceIn(clip.trimStartMs, clip.trimEndMs)
                exoPlayer.seekTo(sourcePos - clip.trimStartMs)
                break
            }
            acc = end
        }
    }

    fun stepFrame(deltaMs: Long) {
        exoPlayer.pause()
        seekToTimelineMs(_uiState.value.playheadMs + deltaMs)
    }

    // ─── Clip Timeline Operations ─────────────────────────────────────────────

    fun updateSelectedClip(
        recordUndo: Boolean = true,
        reloadMedia: Boolean = false,
        block: (VideoClip) -> VideoClip
    ) {
        val clipId = _uiState.value.project.selectedClip?.id ?: return
        commitProjectMutation(recordUndo = recordUndo, reloadMedia = reloadMedia) { proj ->
            proj.copy(
                clips = proj.clips.map { if (it.id == clipId) block(it) else it }
            )
        }
    }

    fun splitSelectedClipAtPlayhead() {
        val proj = _uiState.value.project
        val clip = proj.selectedClip ?: return
        val offset = proj.clipStartOffsetMs(clip.id)
        val relEffective = _uiState.value.playheadMs - offset
        val splitSourceMs = clip.trimStartMs + (relEffective * clip.speed).toLong()
        if (splitSourceMs <= clip.trimStartMs + 200L || splitSourceMs >= clip.trimEndMs - 200L) {
            showBanner("Move playhead inside the clip to split")
            return
        }
        val firstHalf = clip.copy(trimEndMs = splitSourceMs)
        val secondHalf = clip.copy(
            id = UUID.randomUUID().toString(),
            trimStartMs = splitSourceMs
        )
        commitProjectMutation(reloadMedia = true) { p ->
            val idx = p.clips.indexOfFirst { it.id == clip.id }.coerceAtLeast(0)
            val updated = p.clips.toMutableList()
            updated[idx] = firstHalf
            updated.add(idx + 1, secondHalf)
            p.copy(clips = updated, selectedClipId = secondHalf.id)
        }
        _uiState.value.thumbnailsByClipId[clip.id]?.let { thumbs ->
            _uiState.update { it.copy(thumbnailsByClipId = it.thumbnailsByClipId + (secondHalf.id to thumbs)) }
        }
        showBanner("Clip split")
    }

    fun duplicateSelectedClip() {
        val clip = _uiState.value.project.selectedClip ?: return
        val copy = clip.copy(id = UUID.randomUUID().toString())
        commitProjectMutation(reloadMedia = true) { p ->
            val idx = p.clips.indexOfFirst { it.id == clip.id }.coerceAtLeast(0)
            val list = p.clips.toMutableList()
            list.add(idx + 1, copy)
            p.copy(clips = list, selectedClipId = copy.id)
        }
        _uiState.value.thumbnailsByClipId[clip.id]?.let { thumbs ->
            _uiState.update { it.copy(thumbnailsByClipId = it.thumbnailsByClipId + (copy.id to thumbs)) }
        }
    }

    fun deleteSelectedClip() {
        val proj = _uiState.value.project
        if (proj.clips.size <= 1) {
            showBanner("Cannot delete the only clip")
            return
        }
        val clip = proj.selectedClip ?: return
        commitProjectMutation(reloadMedia = true) { p ->
            val remaining = p.clips.filterNot { it.id == clip.id }
            p.copy(clips = remaining, selectedClipId = remaining.firstOrNull()?.id)
        }
    }

    fun moveSelectedClip(delta: Int) {
        val proj = _uiState.value.project
        val idx = proj.clips.indexOfFirst { it.id == proj.selectedClip?.id }
        val target = idx + delta
        if (idx < 0 || target !in proj.clips.indices) return
        commitProjectMutation(reloadMedia = false) { p ->
            val list = p.clips.toMutableList()
            val item = list.removeAt(idx)
            list.add(target, item)
            p.copy(clips = list)
        }
    }

    fun appendMediaFile(file: File, isImage: Boolean) {
        scope.launch {
            val clip = probeClip(Uri.fromFile(file), file.absolutePath, isImage = isImage)
            commitProjectMutation(reloadMedia = true) { p ->
                p.copy(clips = p.clips + clip, selectedClipId = clip.id)
            }
            extractThumbnailsAsync(clip)
            showBanner("Added ${clip.displayName}")
        }
    }

    // ─── Transform, Speed, Color, Filter & FX Helpers ─────────────────────────

    fun updateTrim(startMs: Long, endMs: Long) {
        updateSelectedClip(recordUndo = false, reloadMedia = true) { clip ->
            val s = startMs.coerceIn(0L, (clip.sourceDurationMs - 200L).coerceAtLeast(0L))
            val e = endMs.coerceIn(s + 200L, clip.sourceDurationMs)
            clip.copy(trimStartMs = s, trimEndMs = e)
        }
    }

    fun setSpeed(speed: Float) {
        updateSelectedClip(reloadMedia = false) { it.copy(speed = speed.coerceIn(0.25f, 4.0f)) }
    }

    fun setPreservePitch(preserve: Boolean) {
        updateSelectedClip(reloadMedia = false) { it.copy(preservePitch = preserve) }
    }

    fun rotate90() {
        updateSelectedClip(reloadMedia = false) { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
    }

    fun setStraighten(degrees: Float) {
        updateSelectedClip(recordUndo = false, reloadMedia = false) {
            it.copy(straightenDegrees = degrees.coerceIn(-45f, 45f))
        }
    }

    fun toggleFlipHorizontal() {
        updateSelectedClip(reloadMedia = false) { it.copy(flipHorizontal = !it.flipHorizontal) }
    }

    fun toggleFlipVertical() {
        updateSelectedClip(reloadMedia = false) { it.copy(flipVertical = !it.flipVertical) }
    }

    fun setAspectRatioPreset(preset: AspectRatioPreset) {
        updateSelectedClip(reloadMedia = false) { clip ->
            val targetRatio = preset.ratio
            val crop = if (targetRatio == null) {
                CropBounds()
            } else {
                val srcRatio = clip.width.toFloat() / clip.height.coerceAtLeast(1).toFloat()
                if (srcRatio > targetRatio) {
                    val wFrac = (targetRatio / srcRatio).coerceIn(0.1f, 1f)
                    val margin = (1f - wFrac) / 2f
                    CropBounds(left = margin, top = 0f, right = 1f - margin, bottom = 1f)
                } else {
                    val hFrac = (srcRatio / targetRatio).coerceIn(0.1f, 1f)
                    val margin = (1f - hFrac) / 2f
                    CropBounds(left = 0f, top = margin, right = 1f, bottom = 1f - margin)
                }
            }
            clip.copy(aspectRatioPreset = preset, cropBounds = crop)
        }
    }

    fun setCropBounds(bounds: CropBounds) {
        updateSelectedClip(recordUndo = false, reloadMedia = false) {
            it.copy(cropBounds = bounds, aspectRatioPreset = AspectRatioPreset.FREE)
        }
    }

    fun setFilter(preset: VideoFilterPreset, intensity: Float = 1f) {
        updateSelectedClip(reloadMedia = false) {
            it.copy(filterPreset = preset, filterIntensity = intensity.coerceIn(0f, 1f))
        }
    }

    fun updateColorGrading(transform: (ColorGradingConfig) -> ColorGradingConfig) {
        updateSelectedClip(recordUndo = false, reloadMedia = false) {
            it.copy(colorGrading = transform(it.colorGrading))
        }
    }

    fun resetColorGrading() {
        updateSelectedClip(reloadMedia = false) {
            it.copy(colorGrading = ColorGradingConfig(), filterPreset = VideoFilterPreset.NONE)
        }
    }

    fun updateStylizedEffect(transform: (StylizedEffectConfig) -> StylizedEffectConfig) {
        updateSelectedClip(recordUndo = false, reloadMedia = false) {
            it.copy(stylizedEffect = transform(it.stylizedEffect))
        }
    }

    fun resetStylizedEffects() {
        updateSelectedClip(reloadMedia = false) {
            it.copy(stylizedEffect = StylizedEffectConfig())
        }
    }

    fun updateAudioConfig(transform: (AudioEffectConfig) -> AudioEffectConfig) {
        updateSelectedClip(recordUndo = false, reloadMedia = false) {
            it.copy(audioConfig = transform(it.audioConfig))
        }
    }

    // ─── Text & Sticker/Watermark Overlays ────────────────────────────────────

    fun addTextOverlay(text: String = "Tap to Edit") {
        val start = _uiState.value.playheadMs
        val total = _uiState.value.project.totalDurationMs
        val end = (start + 3000L).coerceAtMost(total).coerceAtLeast(start + 500L)
        val item = TextOverlayItem(text = text, startTimeMs = start, endTimeMs = end)
        commitProjectMutation(updateEffects = false) { p ->
            p.copy(textOverlays = p.textOverlays + item)
        }
        _uiState.update { it.copy(selectedTextOverlayId = item.id) }
    }

    fun updateTextOverlay(id: String, transform: (TextOverlayItem) -> TextOverlayItem) {
        commitProjectMutation(recordUndo = false, updateEffects = false) { p ->
            p.copy(textOverlays = p.textOverlays.map { if (it.id == id) transform(it) else it })
        }
    }

    fun selectTextOverlay(id: String?) {
        _uiState.update { it.copy(selectedTextOverlayId = id) }
    }

    fun deleteTextOverlay(id: String) {
        commitProjectMutation(updateEffects = false) { p ->
            p.copy(textOverlays = p.textOverlays.filterNot { it.id == id })
        }
        _uiState.update {
            it.copy(selectedTextOverlayId = if (it.selectedTextOverlayId == id) null else it.selectedTextOverlayId)
        }
    }

    fun addEmojiSticker(emoji: String) {
        val start = _uiState.value.playheadMs
        val total = _uiState.value.project.totalDurationMs
        val end = (start + 4000L).coerceAtMost(total).coerceAtLeast(start + 500L)
        val item = StickerOverlayItem(label = emoji, emoji = emoji, startTimeMs = start, endTimeMs = end)
        commitProjectMutation(updateEffects = false) { p ->
            p.copy(stickerOverlays = p.stickerOverlays + item)
        }
        _uiState.update { it.copy(selectedStickerOverlayId = item.id) }
    }

    fun addImageWatermark(file: File) {
        val total = _uiState.value.project.totalDurationMs
        val item = StickerOverlayItem(
            label = file.name,
            emoji = null,
            imagePath = file.absolutePath,
            startTimeMs = 0L,
            endTimeMs = total,
            xNorm = 0.85f,
            yNorm = 0.15f,
            scale = 0.7f,
            opacity = 0.85f
        )
        commitProjectMutation(updateEffects = false) { p ->
            p.copy(stickerOverlays = p.stickerOverlays + item)
        }
        _uiState.update { it.copy(selectedStickerOverlayId = item.id) }
        showBanner("Added watermark ${file.name}")
    }

    fun updateStickerOverlay(id: String, transform: (StickerOverlayItem) -> StickerOverlayItem) {
        commitProjectMutation(recordUndo = false, updateEffects = false) { p ->
            p.copy(stickerOverlays = p.stickerOverlays.map { if (it.id == id) transform(it) else it })
        }
    }

    fun selectStickerOverlay(id: String?) {
        _uiState.update { it.copy(selectedStickerOverlayId = id) }
    }

    fun deleteStickerOverlay(id: String) {
        commitProjectMutation(updateEffects = false) { p ->
            p.copy(stickerOverlays = p.stickerOverlays.filterNot { it.id == id })
        }
        _uiState.update {
            it.copy(selectedStickerOverlayId = if (it.selectedStickerOverlayId == id) null else it.selectedStickerOverlayId)
        }
    }

    // ─── Background Audio Track Operations ────────────────────────────────────

    fun addBackgroundAudioTrack(file: File) {
        scope.launch {
            val durMs = withContext(Dispatchers.IO) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(file.absolutePath)
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 15_000L
                } catch (_: Exception) {
                    15_000L
                } finally {
                    runCatching { r.release() }
                }
            }
            val track = AudioTrackItem(
                uri = Uri.fromFile(file),
                filePath = file.absolutePath,
                displayName = file.name,
                sourceDurationMs = durMs,
                trimStartMs = 0L,
                trimEndMs = durMs
            )
            commitProjectMutation(updateEffects = false) { p ->
                p.copy(audioTracks = p.audioTracks + track)
            }
            showBanner("Added audio track: ${file.name}")
        }
    }

    fun updateAudioTrack(id: String, transform: (AudioTrackItem) -> AudioTrackItem) {
        commitProjectMutation(recordUndo = false, updateEffects = false) { p ->
            p.copy(audioTracks = p.audioTracks.map { if (it.id == id) transform(it) else it })
        }
    }

    fun removeAudioTrack(id: String) {
        commitProjectMutation(updateEffects = false) { p ->
            p.copy(audioTracks = p.audioTracks.filterNot { it.id == id })
        }
    }

    // ─── Live Preview Synchronization ─────────────────────────────────────────

    private fun syncPreviewPlayer(forceReloadMedia: Boolean) {
        val clip = _uiState.value.project.selectedClip ?: return
        val signature = "${clip.id}|${clip.uri}|${clip.trimStartMs}|${clip.trimEndMs}|${clip.isImage}"

        // Update GPU uniforms lock-free without re-registering Media3's video input stream.
        livePreviewParams.set(LivePreviewRenderParams.fromClip(clip, applyGeometry = true))

        // Apply live speed, pitch, and volume
        val pitchFactor = if (clip.preservePitch) {
            2.0.pow(clip.audioConfig.pitchSemitones / 12.0).toFloat()
        } else {
            clip.speed * 2.0.pow(clip.audioConfig.pitchSemitones / 12.0).toFloat()
        }.coerceIn(0.25f, 4.0f)
        exoPlayer.playbackParameters = PlaybackParameters(clip.speed.coerceIn(0.25f, 4.0f), pitchFactor)
        exoPlayer.volume = if (clip.audioConfig.isMuted) 0f else clip.audioConfig.volume.coerceIn(0f, 1f)

        val needsReload = forceReloadMedia || signature != lastLoadedClipSignature
        if (needsReload) {
            lastLoadedClipSignature = signature
            val itemBuilder = MediaItem.Builder().setUri(clip.uri)
            if (clip.isImage) {
                itemBuilder.setImageDurationMs(clip.effectiveDurationMs)
            } else if (clip.trimStartMs > 0L || clip.trimEndMs < clip.sourceDurationMs) {
                itemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 100L))
                        .build()
                )
            }
            val wasPlaying = exoPlayer.isPlaying
            exoPlayer.setMediaItem(itemBuilder.build())
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
        } else if (
            !clip.isImage &&
            !exoPlayer.isPlaying &&
            (exoPlayer.playbackState == Player.STATE_READY || exoPlayer.playbackState == Player.STATE_ENDED)
        ) {
            // While paused, re-shade the cached frame in-place using REDRAW.
            try {
                exoPlayer.setVideoEffects(VideoFrameProcessor.REDRAW)
            } catch (_: Exception) {
            }
        }
    }

    // ─── Frame Capture & Export ───────────────────────────────────────────────

    fun captureCurrentFrame() {
        val clip = _uiState.value.project.selectedClip ?: return
        val dirPath = _uiState.value.exportConfig.outputDirPath
            ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath
        val offset = _uiState.value.project.clipStartOffsetMs(clip.id)
        val relPos = (_uiState.value.playheadMs - offset).coerceAtLeast(0L)
        val sourcePosMs = (clip.trimStartMs + (relPos * clip.speed).toLong())
            .coerceIn(clip.trimStartMs, clip.trimEndMs)

        scope.launch {
            runCatching {
                VideoExportEngine.captureFrameToPng(context, clip, sourcePosMs, File(dirPath))
            }.onSuccess { file ->
                showBanner("Saved frame: ${file.name}")
            }.onFailure { err ->
                showBanner("Frame capture failed: ${err.localizedMessage}")
            }
        }
    }

    fun updateExportConfig(transform: (ExportConfig) -> ExportConfig) {
        _uiState.update { it.copy(exportConfig = transform(it.exportConfig)) }
    }

    fun startExport() {
        val state = _uiState.value
        val config = state.exportConfig
        val dir = File(
            config.outputDirPath
                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).absolutePath
        )
        if (!dir.exists()) dir.mkdirs()

        val cleanName = config.outputFileName
            .replace(Regex("[/\\\\:*?\"<>|]"), "_")
            .ifBlank { "prism_edited_${System.currentTimeMillis()}" }
        val ext = config.format.extension
        val finalName = if (cleanName.endsWith(".$ext", ignoreCase = true)) cleanName else "$cleanName.$ext"
        var outFile = File(dir, finalName)
        if (outFile.exists()) {
            outFile = File(dir, "${cleanName}_${System.currentTimeMillis() % 10000}.$ext")
        }

        exoPlayer.pause()

        if (config.format == ExportFormat.GIF) {
            exportJob?.cancel()
            val startedAt = System.currentTimeMillis()
            exportJob = scope.launch {
                _uiState.update {
                    it.copy(exportState = ExportState.Exporting(0, "Encoding animated GIF…", 0L))
                }
                runCatching {
                    GifExporter.exportToGif(
                        context = context,
                        clips = state.project.clips,
                        config = config,
                        outputFile = outFile
                    ) { pct ->
                        _uiState.update {
                            it.copy(
                                exportState = ExportState.Exporting(
                                    progressPercent = pct,
                                    statusText = "Encoding animated GIF ($pct%)…",
                                    elapsedMs = System.currentTimeMillis() - startedAt
                                )
                            )
                        }
                    }
                }.onSuccess {
                    _uiState.update {
                        it.copy(
                            exportState = ExportState.Success(
                                outputPath = outFile.absolutePath,
                                fileSizeBytes = outFile.length(),
                                elapsedMs = System.currentTimeMillis() - startedAt
                            )
                        )
                    }
                }.onFailure { err ->
                    runCatching { if (outFile.exists()) outFile.delete() }
                    _uiState.update {
                        it.copy(exportState = ExportState.Error(err.localizedMessage ?: "GIF export failed"))
                    }
                }
            }
        } else {
            exportEngine.startExport(
                project = state.project,
                config = config,
                outputFile = outFile
            ) { newExportState ->
                _uiState.update { it.copy(exportState = newExportState) }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        exportEngine.cancel()
        _uiState.update { it.copy(exportState = ExportState.Idle) }
    }

    fun resetExportState() {
        _uiState.update { it.copy(exportState = ExportState.Idle) }
    }

    fun showBanner(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
        scope.launch {
            delay(2600L)
            _uiState.update { if (it.statusBanner == message) it.copy(statusBanner = null) else it }
        }
    }

    fun release() {
        playheadJob?.cancel()
        exportJob?.cancel()
        exportEngine.cancel()
        exoPlayer.release()
        _uiState.value.thumbnailsByClipId.values.flatten().forEach {
            runCatching { if (!it.isRecycled) it.recycle() }
        }
        scope.cancel()
    }
}
