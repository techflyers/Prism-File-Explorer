package com.techflyers.compose.file.explorer.screen.viewer.video.editor.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.ui.FileSelectionDialog
import com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerActivity
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.VideoEditorController
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine.LivePreviewRenderParams
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine.computeTransformedFrameGeometry
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.EditorToolTab
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportFormat
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.TextFontStyle
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoClip
import java.io.File
import kotlin.math.roundToInt

private enum class PickerRequest {
    NONE,
    ADD_VIDEO,
    ADD_PHOTO,
    ADD_WATERMARK,
    ADD_AUDIO
}

@OptIn(UnstableApi::class)
@Composable
fun VideoEditorScreen(
    controller: VideoEditorController,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val state by controller.uiState.collectAsState()
    var showExportSheet by remember { mutableStateOf(false) }
    var pickerRequest by remember { mutableStateOf(PickerRequest.NONE) }
    var previewSize by remember { mutableStateOf(IntSize(1, 1)) }

    val selectedClip = state.project.selectedClip

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E1015)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            // ── Top Studio Header ─────────────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF14171F))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedClip?.displayName ?: "Video Editor",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${state.project.clips.size} clip(s) • ${formatEditorTime(state.project.totalDurationMs)}",
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                IconButton(onClick = { controller.undo() }, enabled = state.canUndo) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = "Undo",
                        tint = if (state.canUndo) Color.White else Color.White.copy(alpha = 0.25f)
                    )
                }
                IconButton(onClick = { controller.redo() }, enabled = state.canRedo) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = "Redo",
                        tint = if (state.canRedo) Color.White else Color.White.copy(alpha = 0.25f)
                    )
                }
                IconButton(onClick = { controller.captureCurrentFrame() }) {
                    Icon(
                        Icons.Rounded.CameraAlt,
                        contentDescription = "Capture Frame",
                        tint = Color.White.copy(alpha = 0.85f)
                    )
                }
                Button(
                    onClick = { showExportSheet = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // ── Live Video Preview Viewport ───────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black)
                    .onSizeChanged { previewSize = it },
                contentAlignment = Alignment.Center
            ) {
                if (state.isLoadingInitialClip) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                } else {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                player = controller.exoPlayer
                            }
                        },
                        update = { view ->
                            if (view.player !== controller.exoPlayer) {
                                view.player = controller.exoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Interactive Crop Grid Overlay when Crop tab is open
                    if (state.activeTab == EditorToolTab.TRANSFORM && selectedClip != null) {
                        CropGridOverlay(clip = selectedClip)
                    }

                    // Interactive Draggable Text Overlays visible at current playhead
                    state.project.textOverlays.forEach { item ->
                        if (state.playheadMs in item.startTimeMs..item.endTimeMs) {
                            val isSelected = state.selectedTextOverlayId == item.id
                            val pxX = (item.xNorm * previewSize.width).roundToInt()
                            val pxY = (item.yNorm * previewSize.height).roundToInt()
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .offset { IntOffset((pxX - 90).coerceIn(0, (previewSize.width - 60).coerceAtLeast(0)), (pxY - 30).coerceIn(0, (previewSize.height - 40).coerceAtLeast(0))) }
                                    .pointerInput(item.id, previewSize) {
                                        detectDragGestures(
                                            onDragStart = { controller.selectTextOverlay(item.id) }
                                        ) { change, dragAmount ->
                                            change.consume()
                                            val dx = dragAmount.x / previewSize.width.coerceAtLeast(1)
                                            val dy = dragAmount.y / previewSize.height.coerceAtLeast(1)
                                            controller.updateTextOverlay(item.id) { cur ->
                                                cur.copy(
                                                    xNorm = (cur.xNorm + dx).coerceIn(0.05f, 0.95f),
                                                    yNorm = (cur.yNorm + dy).coerceIn(0.05f, 0.95f)
                                                )
                                            }
                                        }
                                    }
                                    .clickable { controller.selectTextOverlay(item.id) }
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (item.hasBackground) Color(item.backgroundColorArgb) else Color.Transparent)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = item.text,
                                    color = Color(item.colorArgb).copy(alpha = item.opacity),
                                    fontSize = (item.fontSizeSp * 0.68f).sp,
                                    fontWeight = if (item.isBold) FontWeight.Bold else FontWeight.Normal,
                                    fontStyle = if (item.isItalic) FontStyle.Italic else FontStyle.Normal,
                                    fontFamily = when (item.fontStyle) {
                                        TextFontStyle.SANS -> FontFamily.SansSerif
                                        TextFontStyle.SERIF -> FontFamily.Serif
                                        TextFontStyle.MONOSPACE -> FontFamily.Monospace
                                    }
                                )
                            }
                        }
                    }

                    // Interactive Draggable Sticker / Watermark Overlays
                    state.project.stickerOverlays.forEach { item ->
                        if (state.playheadMs in item.startTimeMs..item.endTimeMs) {
                            val isSelected = state.selectedStickerOverlayId == item.id
                            val pxX = (item.xNorm * previewSize.width).roundToInt()
                            val pxY = (item.yNorm * previewSize.height).roundToInt()
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .offset { IntOffset((pxX - 36).coerceIn(0, (previewSize.width - 48).coerceAtLeast(0)), (pxY - 36).coerceIn(0, (previewSize.height - 48).coerceAtLeast(0))) }
                                    .pointerInput(item.id, previewSize) {
                                        detectDragGestures(
                                            onDragStart = { controller.selectStickerOverlay(item.id) }
                                        ) { change, dragAmount ->
                                            change.consume()
                                            val dx = dragAmount.x / previewSize.width.coerceAtLeast(1)
                                            val dy = dragAmount.y / previewSize.height.coerceAtLeast(1)
                                            controller.updateStickerOverlay(item.id) { cur ->
                                                cur.copy(
                                                    xNorm = (cur.xNorm + dx).coerceIn(0.05f, 0.95f),
                                                    yNorm = (cur.yNorm + dy).coerceIn(0.05f, 0.95f)
                                                )
                                            }
                                        }
                                    }
                                    .clickable { controller.selectStickerOverlay(item.id) }
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .padding(4.dp)
                            ) {
                                if (item.emoji != null) {
                                    Text(
                                        text = item.emoji,
                                        fontSize = (32f * item.scale).coerceIn(18f, 72f).sp
                                    )
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color.Black.copy(alpha = 0.55f)
                                    ) {
                                        Text(
                                            text = "Watermark: ${item.label.take(14)}",
                                            color = Color.White.copy(alpha = item.opacity),
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Transient Status Banner
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.statusBanner != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xDD1A1D24)
                    ) {
                        Text(
                            text = state.statusBanner.orEmpty(),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // ── Transport & Timecode Bar ──────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF14171F))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatEditorTime(state.playheadMs),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = { controller.stepFrame(-100L) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.FastRewind, contentDescription = "-100ms", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Surface(
                        onClick = { controller.togglePlayPause() },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    IconButton(onClick = { controller.stepFrame(100L) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.FastForward, contentDescription = "+100ms", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }

                Text(
                    text = formatEditorTime(state.project.totalDurationMs),
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelMedium
                )
            }

            // ── Multi-Track NLE Timeline ──────────────────────────────────────
            NleTimelineStrip(
                clips = state.project.clips,
                selectedClipId = selectedClip?.id,
                thumbnailsByClipId = state.thumbnailsByClipId,
                playheadMs = state.playheadMs,
                totalDurationMs = state.project.totalDurationMs,
                hasAudioTrack = state.project.audioTracks.isNotEmpty(),
                overlayCount = state.project.textOverlays.size + state.project.stickerOverlays.size,
                onSelectClip = { controller.selectClip(it) },
                onScrubToMs = { controller.seekToTimelineMs(it) }
            )

            // ── Active Tool Panel ─────────────────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .background(Color(0xFF12151C))
            ) {
                if (selectedClip != null) {
                    when (state.activeTab) {
                        EditorToolTab.CLIPS -> ClipsToolPanel(
                            clip = selectedClip,
                            clipCount = state.project.clips.size,
                            controller = controller,
                            onAddVideoClip = { pickerRequest = PickerRequest.ADD_VIDEO },
                            onAddPhotoClip = { pickerRequest = PickerRequest.ADD_PHOTO }
                        )
                        EditorToolTab.SPEED -> SpeedToolPanel(selectedClip, controller)
                        EditorToolTab.TRANSFORM -> TransformToolPanel(selectedClip, controller)
                        EditorToolTab.FILTERS -> FiltersToolPanel(selectedClip, controller)
                        EditorToolTab.ADJUST -> AdjustToolPanel(selectedClip, controller)
                        EditorToolTab.FX -> StylizedFxToolPanel(selectedClip, controller)
                        EditorToolTab.TEXT -> TextOverlayToolPanel(state, controller)
                        EditorToolTab.OVERLAY -> StickerOverlayToolPanel(
                            state = state,
                            controller = controller,
                            onPickWatermarkImage = { pickerRequest = PickerRequest.ADD_WATERMARK }
                        )
                        EditorToolTab.AUDIO -> AudioToolPanel(
                            clip = selectedClip,
                            state = state,
                            controller = controller,
                            onPickMusicTrack = { pickerRequest = PickerRequest.ADD_AUDIO },
                            onQuickExtractAudio = {
                                controller.updateExportConfig { it.copy(format = ExportFormat.AUDIO_M4A) }
                                showExportSheet = true
                            }
                        )
                    }
                }
            }

            // ── Bottom 9-Tab Pro Tool Dock ────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0B0D12))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                EditorToolTab.entries.forEach { tab ->
                    val selected = state.activeTab == tab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { controller.selectTab(tab) }
                            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = tabIcon(tab),
                            contentDescription = tab.label,
                            tint = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f),
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }

    // ── Export Bottom Sheet ───────────────────────────────────────────────────
    if (showExportSheet) {
        VideoExportBottomSheet(
            state = state,
            controller = controller,
            onOpenExportedFile = { path ->
                val file = File(path)
                val uri = runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
                }.getOrDefault(Uri.fromFile(file))
                val intent = if (path.endsWith(".mp4", true)) {
                    Intent(context, VideoPlayerActivity::class.java).apply {
                        data = uri
                        putExtra("extra_file_path", path)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    com.techflyers.compose.file.explorer.common.IntentUriHelper.buildViewIntent(
                        uri = uri,
                        mimeType = state.exportConfig.format.mimeType
                    )
                }
                runCatching { context.startActivity(intent) }
            },
            onShareExportedFile = { path ->
                val file = File(path)
                val uri = runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
                }.getOrDefault(Uri.fromFile(file))
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = state.exportConfig.format.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    com.techflyers.compose.file.explorer.common.IntentUriHelper.ensureShareGrant(this)
                }
                runCatching {
                    context.startActivity(
                        com.techflyers.compose.file.explorer.common.IntentUriHelper.createGrantingChooser(
                            shareIntent,
                            "Share Exported Media"
                        )
                    )
                }
            },
            onDismiss = { showExportSheet = false }
        )
    }

    // ── Built-in Prism File Picker for Adding Clips, Photos, Watermarks, Audio ─
    if (pickerRequest != PickerRequest.NONE) {
        val currentDir = selectedClip?.filePath?.let { File(it).parentFile }
        val (title, exts) = when (pickerRequest) {
            PickerRequest.ADD_VIDEO -> "Select Video Clip" to setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v")
            PickerRequest.ADD_PHOTO -> "Select Photo for Slideshow" to setOf("jpg", "jpeg", "png", "webp", "heic")
            PickerRequest.ADD_WATERMARK -> "Select Logo / Watermark Image" to setOf("png", "jpg", "jpeg", "webp")
            PickerRequest.ADD_AUDIO -> "Select Background Audio" to setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")
            PickerRequest.NONE -> "" to emptySet()
        }
        val activeRequest = pickerRequest
        FileSelectionDialog(
            show = true,
            title = title,
            initialDirectory = currentDir,
            allowedExtensions = exts,
            onDismissRequest = { pickerRequest = PickerRequest.NONE },
            onItemsSelected = { files ->
                pickerRequest = PickerRequest.NONE
                val chosen = files.firstOrNull() ?: return@FileSelectionDialog
                when (activeRequest) {
                    PickerRequest.ADD_VIDEO -> controller.appendMediaFile(chosen, isImage = false)
                    PickerRequest.ADD_PHOTO -> controller.appendMediaFile(chosen, isImage = true)
                    PickerRequest.ADD_WATERMARK -> controller.addImageWatermark(chosen)
                    PickerRequest.ADD_AUDIO -> controller.addBackgroundAudioTrack(chosen)
                    PickerRequest.NONE -> Unit
                }
            }
        )
    }
}

@Composable
private fun NleTimelineStrip(
    clips: List<VideoClip>,
    selectedClipId: String?,
    thumbnailsByClipId: Map<String, List<Bitmap>>,
    playheadMs: Long,
    totalDurationMs: Long,
    hasAudioTrack: Boolean,
    overlayCount: Int,
    onSelectClip: (String) -> Unit,
    onScrubToMs: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF171A23))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Playhead Scrubber
        Slider(
            value = playheadMs.toFloat().coerceIn(0f, totalDurationMs.toFloat().coerceAtLeast(1f)),
            onValueChange = { onScrubToMs(it.toLong()) },
            valueRange = 0f..totalDurationMs.toFloat().coerceAtLeast(1f),
            colors = SliderDefaults.colors(
                thumbColor = Color(0xFFFF5252),
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        )

        // Primary Video Filmstrip Track
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            clips.forEachIndexed { idx, clip ->
                val isSelected = clip.id == selectedClipId
                val thumbs = thumbnailsByClipId[clip.id].orEmpty()
                val clipWidthDp = ((clip.effectiveDurationMs / 1000f) * 26f).coerceIn(88f, 240f).dp
                Box(
                    modifier = Modifier
                        .width(clipWidthDp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF262A36))
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onSelectClip(clip.id) }
                ) {
                    if (thumbs.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            thumbs.take(5).forEach { bmp ->
                                if (!bmp.isRecycled) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(3.dp)
                    ) {
                        Text(
                            text = "#${idx + 1} • ${formatEditorTime(clip.effectiveDurationMs)} • ${clip.speed}x",
                            color = Color.White,
                            fontSize = 9.sp,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }

        // Secondary Indicators (Audio & Overlay lanes)
        if (hasAudioTrack || overlayCount > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasAudioTrack) {
                    Surface(shape = RoundedCornerShape(4.dp), color = Color(0xFF1B5E20).copy(alpha = 0.55f)) {
                        Text(
                            text = "♪ Audio Track Active",
                            color = Color(0xFFA5D6A7),
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (overlayCount > 0) {
                    Surface(shape = RoundedCornerShape(4.dp), color = Color(0xFF4A148C).copy(alpha = 0.55f)) {
                        Text(
                            text = "✦ $overlayCount Overlay(s)",
                            color = Color(0xFFCE93D8),
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CropGridOverlay(clip: VideoClip) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val srcW = clip.width.coerceAtLeast(1).toFloat()
        val srcH = clip.height.coerceAtLeast(1).toFloat()
        val geo = computeTransformedFrameGeometry(
            clip.width,
            clip.height,
            LivePreviewRenderParams.fromClip(clip, applyGeometry = true)
        )
        // Match PlayerView RESIZE_MODE_FIT + GlColorAndFxShaderProgram dynamic fitScale
        val viewportScale = minOf(size.width / srcW, size.height / srcH)
        val innerFitScale = minOf(srcW / geo.outputWidth.toFloat(), srcH / geo.outputHeight.toFloat())
        val w = (geo.outputWidth * innerFitScale * viewportScale).coerceIn(1f, size.width)
        val h = (geo.outputHeight * innerFitScale * viewportScale).coerceIn(1f, size.height)
        val left = (size.width - w) * 0.5f
        val top = (size.height - h) * 0.5f

        // Rule-of-thirds alignment frame around the active transformed video region
        drawRect(
            color = Color.White.copy(alpha = 0.85f),
            topLeft = Offset(left, top),
            size = Size(w, h),
            style = Stroke(width = 2.5f)
        )
        val gridColor = Color.White.copy(alpha = 0.42f)
        for (i in 1..2) {
            val gx = left + w * (i / 3f)
            val gy = top + h * (i / 3f)
            drawLine(gridColor, Offset(gx, top), Offset(gx, top + h), strokeWidth = 1.5f)
            drawLine(gridColor, Offset(left, gy), Offset(left + w, gy), strokeWidth = 1.5f)
        }
    }
}

private fun tabIcon(tab: EditorToolTab): ImageVector = when (tab) {
    EditorToolTab.CLIPS -> Icons.Rounded.ContentCut
    EditorToolTab.SPEED -> Icons.Rounded.Speed
    EditorToolTab.TRANSFORM -> Icons.Rounded.Crop
    EditorToolTab.FILTERS -> Icons.Rounded.FilterVintage
    EditorToolTab.ADJUST -> Icons.Rounded.Tune
    EditorToolTab.FX -> Icons.Rounded.AutoFixHigh
    EditorToolTab.TEXT -> Icons.Rounded.TextFields
    EditorToolTab.OVERLAY -> Icons.Rounded.EmojiEmotions
    EditorToolTab.AUDIO -> Icons.Rounded.Audiotrack
}
