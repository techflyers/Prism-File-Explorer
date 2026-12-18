package com.techflyers.compose.file.explorer.screen.viewer.video.editor.model

import android.net.Uri
import java.util.UUID

/**
 * Normalized crop rectangle in [0f..1f] coordinates relative to the source frame.
 */
data class CropBounds(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0.05f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.05f)
    val isFullFrame: Boolean
        get() = left <= 0.002f && top <= 0.002f && right >= 0.998f && bottom >= 0.998f
}

enum class AspectRatioPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    FREE("Free", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_1("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_21_9("21:9", 21f / 9f)
}

enum class VideoFilterPreset(
    val id: String,
    val label: String,
    val previewColorHex: Long
) {
    NONE("none", "Original", 0xFF607D8B),
    VIVID("vivid", "Vivid", 0xFFFF5722),
    CINEMATIC("cinematic", "Cinematic", 0xFF00897B),
    NOIR("noir", "Noir B&W", 0xFF37474F),
    VINTAGE("vintage", "Vintage", 0xFF8D6E63),
    CYBERPUNK("cyberpunk", "Cyberpunk", 0xFFD500F9),
    ARCTIC("arctic", "Arctic", 0xFF29B6F6),
    GOLDEN_HOUR("golden", "Golden", 0xFFFFB300),
    RETRO_VHS("vhs", "Retro VHS", 0xFFE91E63),
    MATTE("matte", "Matte", 0xFF78909C),
    DRAMATIC("dramatic", "Dramatic", 0xFF455A64),
    WARM_FILM("warm_film", "Warm Film", 0xFFFF7043)
}

/**
 * 10-point GPU color grading parameters.
 * Zero values represent identity (no-op).
 */
data class ColorGradingConfig(
    val exposure: Float = 0f,      // -1f..1f (EV stops)
    val brightness: Float = 0f,    // -0.5f..0.5f
    val contrast: Float = 0f,      // -0.5f..1.0f
    val saturation: Float = 0f,    // -1f..1f
    val temperature: Float = 0f,   // -1f..1f (cool..warm)
    val tint: Float = 0f,          // -1f..1f (green..magenta)
    val highlights: Float = 0f,    // -1f..1f
    val shadows: Float = 0f,       // -1f..1f
    val vibrance: Float = 0f,      // -1f..1f
    val sharpen: Float = 0f,       // 0f..1f
    val vignette: Float = 0f       // 0f..1f
) {
    val isIdentity: Boolean
        get() = exposure == 0f && brightness == 0f && contrast == 0f &&
            saturation == 0f && temperature == 0f && tint == 0f &&
            highlights == 0f && shadows == 0f && vibrance == 0f &&
            sharpen == 0f && vignette == 0f
}

/**
 * Stylized single-pass GPU effects.
 */
data class StylizedEffectConfig(
    val glitchIntensity: Float = 0f,   // 0f..1f (chromatic aberration + scanline jitter)
    val pixelateAmount: Float = 0f,    // 0f..1f (mosaic block size)
    val blurRadius: Float = 0f,        // 0f..1f (box/gaussian blur)
    val edgeDetectAmount: Float = 0f,  // 0f..1f (Sobel sketch blend)
    val filmGrain: Float = 0f,         // 0f..1f (time-animated procedural grain)
    val invertColors: Boolean = false
) {
    val isIdentity: Boolean
        get() = glitchIntensity == 0f && pixelateAmount == 0f && blurRadius == 0f &&
            edgeDetectAmount == 0f && filmGrain == 0f && !invertColors
}

/**
 * Audio processing parameters for a clip or music track.
 */
data class AudioEffectConfig(
    val volume: Float = 1f,          // 0f..2f (0%..200%)
    val isMuted: Boolean = false,
    val fadeInMs: Long = 0L,         // 0..5000ms
    val fadeOutMs: Long = 0L,        // 0..5000ms
    val bassGainDb: Float = 0f,      // -12f..12f
    val trebleGainDb: Float = 0f,    // -12f..12f
    val pitchSemitones: Float = 0f   // -12f..12f
) {
    val isIdentity: Boolean
        get() = !isMuted && volume == 1f && fadeInMs == 0L && fadeOutMs == 0L &&
            bassGainDb == 0f && trebleGainDb == 0f && pitchSemitones == 0f
}

/**
 * Single clip on the primary video timeline (video or still image).
 */
data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val filePath: String? = null,
    val displayName: String = "Clip",
    val isImage: Boolean = false,
    val sourceDurationMs: Long = 5000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val width: Int = 1920,
    val height: Int = 1080,
    val speed: Float = 1f,                   // 0.25f..4.0f
    val preservePitch: Boolean = true,
    val rotationDegrees: Int = 0,            // 0, 90, 180, 270
    val straightenDegrees: Float = 0f,       // -45f..45f
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropBounds: CropBounds = CropBounds(),
    val aspectRatioPreset: AspectRatioPreset = AspectRatioPreset.ORIGINAL,
    val filterPreset: VideoFilterPreset = VideoFilterPreset.NONE,
    val filterIntensity: Float = 1f,
    val colorGrading: ColorGradingConfig = ColorGradingConfig(),
    val stylizedEffect: StylizedEffectConfig = StylizedEffectConfig(),
    val audioConfig: AudioEffectConfig = AudioEffectConfig()
) {
    val trimmedSourceDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(100L)

    val effectiveDurationMs: Long
        get() = (trimmedSourceDurationMs / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(100L)

    val hasVisualEffects: Boolean
        get() = rotationDegrees % 360 != 0 ||
            straightenDegrees != 0f ||
            flipHorizontal || flipVertical ||
            !cropBounds.isFullFrame ||
            filterPreset != VideoFilterPreset.NONE ||
            !colorGrading.isIdentity ||
            !stylizedEffect.isIdentity
}

enum class TextFontStyle(val label: String) {
    SANS("Sans"),
    SERIF("Serif"),
    MONOSPACE("Mono")
}

data class TextOverlayItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "Title",
    val startTimeMs: Long = 0L,
    val endTimeMs: Long = 3000L,
    val xNorm: Float = 0.5f,                 // 0f..1f (center = 0.5)
    val yNorm: Float = 0.5f,                 // 0f..1f (center = 0.5)
    val fontSizeSp: Float = 28f,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
    val backgroundColorArgb: Int = 0x88000000.toInt(),
    val strokeColorArgb: Int = 0xFF000000.toInt(),
    val hasStroke: Boolean = true,
    val hasBackground: Boolean = true,
    val isBold: Boolean = true,
    val isItalic: Boolean = false,
    val fontStyle: TextFontStyle = TextFontStyle.SANS,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1f
)

data class StickerOverlayItem(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "⭐",
    val emoji: String? = "⭐",
    val imagePath: String? = null,           // Non-null for PNG/JPG logo or watermark
    val startTimeMs: Long = 0L,
    val endTimeMs: Long = 4000L,
    val xNorm: Float = 0.8f,
    val yNorm: Float = 0.2f,
    val scale: Float = 1f,                   // 0.3f..3.0f
    val rotationDegrees: Float = 0f,
    val opacity: Float = 0.95f
)

data class AudioTrackItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val filePath: String? = null,
    val displayName: String = "Audio",
    val sourceDurationMs: Long = 10000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val volume: Float = 0.8f,
    val fadeInMs: Long = 500L,
    val fadeOutMs: Long = 500L,
    val loopToFill: Boolean = true
)

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    MP4_H264("MP4 (H.264)", "mp4", "video/mp4"),
    MP4_H265("MP4 (HEVC / H.265)", "mp4", "video/mp4"),
    AUDIO_M4A("Audio Only (M4A)", "m4a", "audio/mp4"),
    GIF("Animated GIF", "gif", "image/gif")
}

enum class ExportResolution(val label: String, val maxHeight: Int) {
    ORIGINAL("Original", 0),
    UHD_4K("4K (2160p)", 2160),
    FHD_1080P("1080p HD", 1080),
    HD_720P("720p HD", 720),
    SD_480P("480p SD", 480),
    LOW_360P("360p Compact", 360)
}

enum class ExportQualityPreset(val label: String, val bitrateMbps: Float) {
    FAST_TRIM("Lossless Fast Trim", 0f),
    ULTRA("Ultra (16 Mbps)", 16f),
    HIGH("High (10 Mbps)", 10f),
    BALANCED("Balanced (5 Mbps)", 5f),
    COMPACT("Compact / Share (2 Mbps)", 2f),
    CUSTOM("Custom Bitrate", 6f)
}

data class ExportConfig(
    val outputFileName: String = "edited_video",
    val outputDirPath: String? = null,
    val format: ExportFormat = ExportFormat.MP4_H264,
    val resolution: ExportResolution = ExportResolution.ORIGINAL,
    val targetFps: Int = 0, // 0 = Original, or 24 / 30 / 60
    val qualityPreset: ExportQualityPreset = ExportQualityPreset.HIGH,
    val customBitrateMbps: Float = 8f,
    val removeAudio: Boolean = false,
    val gifFps: Int = 10,
    val gifMaxWidth: Int = 420
) {
    val effectiveBitrateBps: Int
        get() {
            val baseMbps = if (qualityPreset == ExportQualityPreset.CUSTOM) {
                customBitrateMbps
            } else {
                qualityPreset.bitrateMbps
            }
            val codecFactor = if (format == ExportFormat.MP4_H265) 0.72f else 1f
            return (baseMbps * codecFactor * 1_000_000f).toInt().coerceIn(500_000, 50_000_000)
        }
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(
        val progressPercent: Int,
        val statusText: String,
        val elapsedMs: Long = 0L
    ) : ExportState
    data class Success(
        val outputPath: String,
        val fileSizeBytes: Long,
        val elapsedMs: Long
    ) : ExportState
    data class Error(val message: String) : ExportState
}

enum class EditorToolTab(val label: String) {
    CLIPS("Clips"),
    SPEED("Speed"),
    TRANSFORM("Crop"),
    FILTERS("Filters"),
    ADJUST("Adjust"),
    FX("FX"),
    TEXT("Text"),
    OVERLAY("Overlay"),
    AUDIO("Audio")
}

/**
 * Immutable snapshot of the entire NLE project for clean Undo/Redo history.
 */
data class VideoProjectSnapshot(
    val clips: List<VideoClip> = emptyList(),
    val selectedClipId: String? = null,
    val textOverlays: List<TextOverlayItem> = emptyList(),
    val stickerOverlays: List<StickerOverlayItem> = emptyList(),
    val audioTracks: List<AudioTrackItem> = emptyList()
) {
    val selectedClip: VideoClip?
        get() = clips.firstOrNull { it.id == selectedClipId } ?: clips.firstOrNull()

    val totalDurationMs: Long
        get() = clips.sumOf { it.effectiveDurationMs }.coerceAtLeast(100L)

    fun clipStartOffsetMs(clipId: String): Long {
        var acc = 0L
        for (c in clips) {
            if (c.id == clipId) return acc
            acc += c.effectiveDurationMs
        }
        return 0L
    }
}
