package com.techflyers.compose.file.explorer.screen.viewer.video.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.VideoEditorController
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.VideoEditorUiState
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine.VideoExportEngine
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.AspectRatioPreset
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportFormat
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportQualityPreset
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportResolution
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportState
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.TextFontStyle
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoClip
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoFilterPreset
import kotlin.math.roundToInt

private val QUICK_EMOJIS = listOf(
    "⭐", "🔥", "❤️", "😂", "🎉", "💯", "🎬", "🎵", "⚡", "✨", "🚀", "👍", "👑", "📍"
)

private val COLOR_SWATCHES = listOf(
    0xFFFFFFFF.toInt(),
    0xFF000000.toInt(),
    0xFFFFEB3B.toInt(),
    0xFFFF5252.toInt(),
    0xFF40C4FF.toInt(),
    0xFF69F0AE.toInt(),
    0xFFE040FB.toInt(),
    0xFFFF9100.toInt()
)

@Composable
internal fun ClipsToolPanel(
    clip: VideoClip,
    clipCount: Int,
    controller: VideoEditorController,
    onAddVideoClip: () -> Unit,
    onAddPhotoClip: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Quick Action Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolActionChip(Icons.Rounded.ContentCut, "Split") { controller.splitSelectedClipAtPlayhead() }
            ToolActionChip(Icons.Rounded.Movie, "+ Video", onClick = onAddVideoClip)
            ToolActionChip(Icons.Rounded.AddPhotoAlternate, "+ Photo", onClick = onAddPhotoClip)
            ToolActionChip(Icons.Rounded.ContentCopy, "Duplicate") { controller.duplicateSelectedClip() }
            if (clipCount > 1) {
                ToolActionChip(Icons.AutoMirrored.Rounded.ArrowBack, "Move Left") { controller.moveSelectedClip(-1) }
                ToolActionChip(Icons.AutoMirrored.Rounded.ArrowForward, "Move Right") { controller.moveSelectedClip(1) }
                ToolActionChip(Icons.Rounded.Delete, "Delete", isDestructive = true) { controller.deleteSelectedClip() }
            }
        }

        // Precision Trim Slider
        val maxMs = clip.sourceDurationMs.coerceAtLeast(500L).toFloat()
        val startMs = clip.trimStartMs.toFloat().coerceIn(0f, maxMs)
        val endMs = clip.trimEndMs.toFloat().coerceIn(startMs, maxMs)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Trim: ${formatEditorTime(clip.trimStartMs)} → ${formatEditorTime(clip.trimEndMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )
            Text(
                text = "Dur: ${formatEditorTime(clip.effectiveDurationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        RangeSlider(
            value = startMs..endMs,
            onValueChange = { range ->
                controller.updateTrim(range.start.toLong(), range.endInclusive.toLong())
            },
            valueRange = 0f..maxMs,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun SpeedToolPanel(
    clip: VideoClip,
    controller: VideoEditorController
) {
    val presets = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LabeledSlider(
            label = "Playback Speed",
            valueText = String.format("%.2fx", clip.speed),
            value = clip.speed,
            valueRange = 0.25f..4.0f,
            onValueChange = { controller.setSpeed((it * 20f).roundToInt() / 20f) }
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { spd ->
                FilterChip(
                    selected = kotlin.math.abs(clip.speed - spd) < 0.03f,
                    onClick = { controller.setSpeed(spd) },
                    label = { Text("${spd}x", fontSize = 12.sp) }
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Preserve Audio Pitch", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Keep voices natural when speeding up or slowing down",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Switch(
                checked = clip.preservePitch,
                onCheckedChange = { controller.setPreservePitch(it) }
            )
        }
    }
}

@Composable
internal fun TransformToolPanel(
    clip: VideoClip,
    controller: VideoEditorController
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolActionChip(Icons.AutoMirrored.Rounded.RotateRight, "Rotate 90° (${clip.rotationDegrees}°)") {
                controller.rotate90()
            }
            ToolActionChip(
                Icons.Rounded.Flip,
                if (clip.flipHorizontal) "Flip H ✓" else "Flip H"
            ) { controller.toggleFlipHorizontal() }
            ToolActionChip(
                Icons.Rounded.Flip,
                if (clip.flipVertical) "Flip V ✓" else "Flip V"
            ) { controller.toggleFlipVertical() }
        }

        LabeledSlider(
            label = "Straighten Angle",
            valueText = "${clip.straightenDegrees.roundToInt()}°",
            value = clip.straightenDegrees,
            valueRange = -45f..45f,
            onValueChange = { controller.setStraighten(it) }
        )

        Text(
            text = "Aspect Ratio / Crop Preset",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.75f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AspectRatioPreset.entries.forEach { preset ->
                FilterChip(
                    selected = clip.aspectRatioPreset == preset,
                    onClick = { controller.setAspectRatioPreset(preset) },
                    label = { Text(preset.label, fontSize = 12.sp) }
                )
            }
        }
    }
}

@Composable
internal fun FiltersToolPanel(
    clip: VideoClip,
    controller: VideoEditorController
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VideoFilterPreset.entries.forEach { preset ->
                val selected = clip.filterPreset == preset
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { controller.setFilter(preset, clip.filterIntensity) }
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .background(Color(0xFF1A1C22))
                        .padding(6.dp)
                        .width(68.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(preset.previewColorHex))
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = preset.label,
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (clip.filterPreset != VideoFilterPreset.NONE) {
            LabeledSlider(
                label = "Filter Intensity",
                valueText = "${(clip.filterIntensity * 100).roundToInt()}%",
                value = clip.filterIntensity,
                valueRange = 0f..1f,
                onValueChange = { controller.setFilter(clip.filterPreset, it) }
            )
        }
    }
}

@Composable
internal fun AdjustToolPanel(
    clip: VideoClip,
    controller: VideoEditorController
) {
    val cg = clip.colorGrading
    var selectedParam by remember { mutableStateOf("Exposure") }
    val params = listOf(
        "Exposure" to (cg.exposure to (-1f..1f)),
        "Brightness" to (cg.brightness to (-0.5f..0.5f)),
        "Contrast" to (cg.contrast to (-0.5f..1.0f)),
        "Saturation" to (cg.saturation to (-1f..1f)),
        "Temp" to (cg.temperature to (-1f..1f)),
        "Tint" to (cg.tint to (-1f..1f)),
        "Highlights" to (cg.highlights to (-1f..1f)),
        "Shadows" to (cg.shadows to (-1f..1f)),
        "Vibrance" to (cg.vibrance to (-1f..1f)),
        "Sharpen" to (cg.sharpen to (0f..1f)),
        "Vignette" to (cg.vignette to (0f..1f))
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            params.forEach { (name, pair) ->
                val active = kotlin.math.abs(pair.first) > 0.01f
                FilterChip(
                    selected = selectedParam == name,
                    onClick = { selectedParam = name },
                    label = {
                        Text(
                            text = if (active) "$name •" else name,
                            fontSize = 12.sp
                        )
                    }
                )
            }
            TextButton(onClick = { controller.resetColorGrading() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset", fontSize = 12.sp)
            }
        }

        val currentEntry = params.first { it.first == selectedParam }
        val currentVal = currentEntry.second.first
        val range = currentEntry.second.second

        LabeledSlider(
            label = selectedParam,
            valueText = String.format("%+.2f", currentVal),
            value = currentVal,
            valueRange = range,
            onValueChange = { v ->
                controller.updateColorGrading { c ->
                    when (selectedParam) {
                        "Exposure" -> c.copy(exposure = v)
                        "Brightness" -> c.copy(brightness = v)
                        "Contrast" -> c.copy(contrast = v)
                        "Saturation" -> c.copy(saturation = v)
                        "Temp" -> c.copy(temperature = v)
                        "Tint" -> c.copy(tint = v)
                        "Highlights" -> c.copy(highlights = v)
                        "Shadows" -> c.copy(shadows = v)
                        "Vibrance" -> c.copy(vibrance = v)
                        "Sharpen" -> c.copy(sharpen = v)
                        "Vignette" -> c.copy(vignette = v)
                        else -> c
                    }
                }
            }
        )
    }
}

@Composable
internal fun StylizedFxToolPanel(
    clip: VideoClip,
    controller: VideoEditorController
) {
    val fx = clip.stylizedEffect
    var selectedFx by remember { mutableStateOf("Glitch") }
    val fxList = listOf(
        "Glitch" to fx.glitchIntensity,
        "Pixelate" to fx.pixelateAmount,
        "Blur" to fx.blurRadius,
        "Edge Sketch" to fx.edgeDetectAmount,
        "Film Grain" to fx.filmGrain
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            fxList.forEach { (name, value) ->
                FilterChip(
                    selected = selectedFx == name,
                    onClick = { selectedFx = name },
                    label = { Text(if (value > 0.01f) "$name •" else name, fontSize = 12.sp) }
                )
            }
            FilterChip(
                selected = fx.invertColors,
                onClick = { controller.updateStylizedEffect { it.copy(invertColors = !it.invertColors) } },
                label = { Text("Invert", fontSize = 12.sp) }
            )
            TextButton(onClick = { controller.resetStylizedEffects() }) {
                Text("Reset", fontSize = 12.sp)
            }
        }

        val currentVal = fxList.first { it.first == selectedFx }.second
        LabeledSlider(
            label = "$selectedFx Intensity",
            valueText = "${(currentVal * 100).roundToInt()}%",
            value = currentVal,
            valueRange = 0f..1f,
            onValueChange = { v ->
                controller.updateStylizedEffect { e ->
                    when (selectedFx) {
                        "Glitch" -> e.copy(glitchIntensity = v)
                        "Pixelate" -> e.copy(pixelateAmount = v)
                        "Blur" -> e.copy(blurRadius = v)
                        "Edge Sketch" -> e.copy(edgeDetectAmount = v)
                        "Film Grain" -> e.copy(filmGrain = v)
                        else -> e
                    }
                }
            }
        )
    }
}

@Composable
internal fun TextOverlayToolPanel(
    state: VideoEditorUiState,
    controller: VideoEditorController
) {
    val selected = state.project.textOverlays.firstOrNull { it.id == state.selectedTextOverlayId }
        ?: state.project.textOverlays.lastOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolActionChip(Icons.Rounded.TextFields, "+ Add Text") {
                controller.addTextOverlay("New Title")
            }
            state.project.textOverlays.forEach { item ->
                FilterChip(
                    selected = selected?.id == item.id,
                    onClick = { controller.selectTextOverlay(item.id) },
                    label = {
                        Text(item.text.take(12), fontSize = 12.sp, maxLines = 1)
                    }
                )
            }
        }

        if (selected != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = selected.text,
                    onValueChange = { txt ->
                        controller.updateTextOverlay(selected.id) { it.copy(text = txt) }
                    },
                    label = { Text("Title / Caption") },
                    singleLine = false,
                    maxLines = 2,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { controller.deleteTextOverlay(selected.id) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete Text", tint = MaterialTheme.colorScheme.error)
                }
            }

            // Font style + Bold / Italic / BG / Stroke
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TextFontStyle.entries.forEach { fs ->
                    FilterChip(
                        selected = selected.fontStyle == fs,
                        onClick = { controller.updateTextOverlay(selected.id) { it.copy(fontStyle = fs) } },
                        label = { Text(fs.label, fontSize = 11.sp) }
                    )
                }
                FilterChip(
                    selected = selected.isBold,
                    onClick = { controller.updateTextOverlay(selected.id) { it.copy(isBold = !it.isBold) } },
                    label = { Text("B", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                )
                FilterChip(
                    selected = selected.hasBackground,
                    onClick = { controller.updateTextOverlay(selected.id) { it.copy(hasBackground = !it.hasBackground) } },
                    label = { Text("Pill BG", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = selected.hasStroke,
                    onClick = { controller.updateTextOverlay(selected.id) { it.copy(hasStroke = !it.hasStroke) } },
                    label = { Text("Outline", fontSize = 11.sp) }
                )
            }

            // Color swatches
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                COLOR_SWATCHES.forEach { argb ->
                    val isSelected = selected.colorArgb == argb
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.4f),
                                shape = CircleShape
                            )
                            .clickable {
                                controller.updateTextOverlay(selected.id) { it.copy(colorArgb = argb) }
                            }
                    )
                }
            }

            LabeledSlider(
                label = "Text Size",
                valueText = "${selected.fontSizeSp.roundToInt()}sp",
                value = selected.fontSizeSp,
                valueRange = 14f..64f,
                onValueChange = { sz -> controller.updateTextOverlay(selected.id) { it.copy(fontSizeSp = sz) } }
            )

            val maxT = state.project.totalDurationMs.toFloat().coerceAtLeast(500f)
            Text(
                text = "Visible: ${formatEditorTime(selected.startTimeMs)} → ${formatEditorTime(selected.endTimeMs)} (Drag text on preview to position)",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f)
            )
            RangeSlider(
                value = selected.startTimeMs.toFloat().coerceIn(0f, maxT)..selected.endTimeMs.toFloat().coerceIn(0f, maxT),
                onValueChange = { r ->
                    controller.updateTextOverlay(selected.id) {
                        it.copy(startTimeMs = r.start.toLong(), endTimeMs = r.endInclusive.toLong().coerceAtLeast(r.start.toLong() + 200L))
                    }
                },
                valueRange = 0f..maxT
            )
        } else {
            Text(
                text = "Tap '+ Add Text' to place timed titles, captions, or lower-thirds on your video.",
                color = Color.White.copy(alpha = 0.65f),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
internal fun StickerOverlayToolPanel(
    state: VideoEditorUiState,
    controller: VideoEditorController,
    onPickWatermarkImage: () -> Unit
) {
    val selected = state.project.stickerOverlays.firstOrNull { it.id == state.selectedStickerOverlayId }
        ?: state.project.stickerOverlays.lastOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolActionChip(Icons.Rounded.Image, "+ Logo / Watermark", onClick = onPickWatermarkImage)
            QUICK_EMOJIS.forEach { emoji ->
                Surface(
                    onClick = { controller.addEmojiSticker(emoji) },
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF23262F)
                ) {
                    Text(
                        text = emoji,
                        fontSize = 20.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (selected != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Selected: ${selected.label}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge
                )
                IconButton(onClick = { controller.deleteStickerOverlay(selected.id) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete Overlay", tint = MaterialTheme.colorScheme.error)
                }
            }
            LabeledSlider(
                label = "Scale",
                valueText = String.format("%.2fx", selected.scale),
                value = selected.scale,
                valueRange = 0.25f..2.5f,
                onValueChange = { sc -> controller.updateStickerOverlay(selected.id) { it.copy(scale = sc) } }
            )
            LabeledSlider(
                label = "Opacity",
                valueText = "${(selected.opacity * 100).roundToInt()}%",
                value = selected.opacity,
                valueRange = 0.1f..1f,
                onValueChange = { op -> controller.updateStickerOverlay(selected.id) { it.copy(opacity = op) } }
            )
        }
    }
}

@Composable
internal fun AudioToolPanel(
    clip: VideoClip,
    state: VideoEditorUiState,
    controller: VideoEditorController,
    onPickMusicTrack: () -> Unit,
    onQuickExtractAudio: () -> Unit
) {
    val ac = clip.audioConfig
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolActionChip(
                icon = if (ac.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                label = if (ac.isMuted) "Unmute Clip" else "Mute Clip"
            ) {
                controller.updateAudioConfig { it.copy(isMuted = !it.isMuted) }
            }
            ToolActionChip(Icons.Rounded.Audiotrack, "+ Add Music Track", onClick = onPickMusicTrack)
            ToolActionChip(Icons.Rounded.Add, "Extract Audio (M4A)", onClick = onQuickExtractAudio)
        }

        LabeledSlider(
            label = "Clip Volume",
            valueText = "${(ac.volume * 100).roundToInt()}%",
            value = ac.volume,
            valueRange = 0f..2f,
            onValueChange = { v -> controller.updateAudioConfig { it.copy(volume = v, isMuted = v <= 0.005f) } }
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                LabeledSlider(
                    label = "Fade In",
                    valueText = String.format("%.1fs", ac.fadeInMs / 1000f),
                    value = ac.fadeInMs / 1000f,
                    valueRange = 0f..5f,
                    onValueChange = { s -> controller.updateAudioConfig { it.copy(fadeInMs = (s * 1000).toLong()) } }
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                LabeledSlider(
                    label = "Fade Out",
                    valueText = String.format("%.1fs", ac.fadeOutMs / 1000f),
                    value = ac.fadeOutMs / 1000f,
                    valueRange = 0f..5f,
                    onValueChange = { s -> controller.updateAudioConfig { it.copy(fadeOutMs = (s * 1000).toLong()) } }
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                LabeledSlider(
                    label = "Bass EQ",
                    valueText = String.format("%+.0f dB", ac.bassGainDb),
                    value = ac.bassGainDb,
                    valueRange = -12f..12f,
                    onValueChange = { db -> controller.updateAudioConfig { it.copy(bassGainDb = db) } }
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                LabeledSlider(
                    label = "Treble EQ",
                    valueText = String.format("%+.0f dB", ac.trebleGainDb),
                    value = ac.trebleGainDb,
                    valueRange = -12f..12f,
                    onValueChange = { db -> controller.updateAudioConfig { it.copy(trebleGainDb = db) } }
                )
            }
        }

        LabeledSlider(
            label = "Pitch Shift",
            valueText = String.format("%+.0f st", ac.pitchSemitones),
            value = ac.pitchSemitones,
            valueRange = -12f..12f,
            onValueChange = { st -> controller.updateAudioConfig { it.copy(pitchSemitones = st.roundToInt().toFloat()) } }
        )

        if (state.project.audioTracks.isNotEmpty()) {
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            Text(
                text = "Background Music Tracks (${state.project.audioTracks.size})",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )
            state.project.audioTracks.forEach { track ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1E222B),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track.displayName,
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { controller.removeAudioTrack(track.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                            }
                        }
                        LabeledSlider(
                            label = "Track Mix Volume",
                            valueText = "${(track.volume * 100).roundToInt()}%",
                            value = track.volume,
                            valueRange = 0f..1.5f,
                            onValueChange = { v -> controller.updateAudioTrack(track.id) { it.copy(volume = v) } }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VideoExportBottomSheet(
    state: VideoEditorUiState,
    controller: VideoEditorController,
    onOpenExportedFile: (String) -> Unit,
    onShareExportedFile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val cfg = state.exportConfig
    val estMb = VideoExportEngine.estimateFileSizeMb(state.project.totalDurationMs, cfg)

    ModalBottomSheet(
        onDismissRequest = {
            if (state.exportState !is ExportState.Exporting) onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Export Video",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                if (state.exportState !is ExportState.Exporting) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
            }

            when (val es = state.exportState) {
                is ExportState.Exporting -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${es.progressPercent}%",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        LinearProgressIndicator(
                            progress = { (es.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Text(
                            text = "${es.statusText} • ${String.format("%.1fs", es.elapsedMs / 1000f)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = { controller.cancelExport() }) {
                            Text("Cancel Export")
                        }
                    }
                }

                is ExportState.Success -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF4CAF50),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "Export Complete",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${java.io.File(es.outputPath).name}\n${String.format("%.2f MB", es.fileSizeBytes / (1024f * 1024f))} • ${String.format("%.1fs", es.elapsedMs / 1000f)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onShareExportedFile(es.outputPath) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share")
                            }
                            Button(
                                onClick = { onOpenExportedFile(es.outputPath) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open")
                            }
                        }
                        TextButton(onClick = { controller.resetExportState() }) {
                            Text("Export Another Version")
                        }
                    }
                }

                is ExportState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "Export Failed",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = es.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { controller.resetExportState() }) {
                            Text("Try Again")
                        }
                    }
                }

                ExportState.Idle -> {
                    OutlinedTextField(
                        value = cfg.outputFileName,
                        onValueChange = { name -> controller.updateExportConfig { it.copy(outputFileName = name) } },
                        label = { Text("Output Filename") },
                        suffix = { Text(".${cfg.format.extension}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Format & Codec", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExportFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = cfg.format == fmt,
                                onClick = { controller.updateExportConfig { it.copy(format = fmt) } },
                                label = { Text(fmt.label, fontSize = 12.sp) }
                            )
                        }
                    }

                    if (cfg.format == ExportFormat.MP4_H264 || cfg.format == ExportFormat.MP4_H265) {
                        Text("Resolution", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExportResolution.entries.forEach { res ->
                                FilterChip(
                                    selected = cfg.resolution == res,
                                    onClick = { controller.updateExportConfig { it.copy(resolution = res) } },
                                    label = { Text(res.label, fontSize = 12.sp) }
                                )
                            }
                        }

                        Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Original", 24 to "24 fps", 30 to "30 fps", 60 to "60 fps").forEach { (fps, label) ->
                                FilterChip(
                                    selected = cfg.targetFps == fps,
                                    onClick = { controller.updateExportConfig { it.copy(targetFps = fps) } },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }

                        Text("Quality / Compression", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExportQualityPreset.entries.forEach { qp ->
                                FilterChip(
                                    selected = cfg.qualityPreset == qp,
                                    onClick = { controller.updateExportConfig { it.copy(qualityPreset = qp) } },
                                    label = { Text(qp.label, fontSize = 12.sp) }
                                )
                            }
                        }

                        if (cfg.qualityPreset == ExportQualityPreset.CUSTOM) {
                            LabeledSlider(
                                label = "Custom Video Bitrate",
                                valueText = "${cfg.customBitrateMbps.roundToInt()} Mbps",
                                value = cfg.customBitrateMbps,
                                valueRange = 1f..35f,
                                onValueChange = { mbps -> controller.updateExportConfig { it.copy(customBitrateMbps = mbps) } },
                                lightText = false
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Remove Audio Track (Mute Output)", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = cfg.removeAudio,
                                onCheckedChange = { r -> controller.updateExportConfig { it.copy(removeAudio = r) } }
                            )
                        }
                    } else if (cfg.format == ExportFormat.GIF) {
                        LabeledSlider(
                            label = "GIF Frame Rate",
                            valueText = "${cfg.gifFps} fps",
                            value = cfg.gifFps.toFloat(),
                            valueRange = 5f..18f,
                            onValueChange = { f -> controller.updateExportConfig { it.copy(gifFps = f.roundToInt()) } },
                            lightText = false
                        )
                        LabeledSlider(
                            label = "GIF Max Width",
                            valueText = "${cfg.gifMaxWidth}px",
                            value = cfg.gifMaxWidth.toFloat(),
                            valueRange = 240f..600f,
                            onValueChange = { w -> controller.updateExportConfig { it.copy(gifMaxWidth = (w / 20f).roundToInt() * 20) } },
                            lightText = false
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Duration: ${formatEditorTime(state.project.totalDurationMs)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Est. Size: ~${String.format("%.1f MB", estMb)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Button(
                        onClick = { controller.startExport() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Start Hardware Export", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun ToolActionChip(
    icon: ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (isDestructive) Color(0x33FF5252) else Color(0xFF23262F)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isDestructive) Color(0xFFFF6E6E) else Color.White,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = if (isDestructive) Color(0xFFFF8A8A) else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
internal fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    lightText: Boolean = true
) {
    val labelColor = if (lightText) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurface
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, color = labelColor, style = MaterialTheme.typography.labelMedium)
            Text(
                text = valueText,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

internal fun formatEditorTime(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val totalSec = clamped / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val tenths = (clamped % 1000L) / 100L
    return String.format("%02d:%02d.%d", mins, secs, tenths)
}
