package com.techflyers.compose.file.explorer.screen.viewer.model3d.model

import android.net.Uri

enum class BackdropPreset(val label: String, val clearRgb: DoubleArray, val isLight: Boolean) {
    DARK_STUDIO("Dark Studio", doubleArrayOf(0.06, 0.07, 0.09, 1.0), false),
    LIGHT_STUDIO("Light Studio", doubleArrayOf(0.92, 0.93, 0.96, 1.0), true),
    SHOWROOM("Showroom Blue", doubleArrayOf(0.07, 0.11, 0.18, 1.0), false)
}

enum class CameraPreset(val label: String, val eyeX: Float, val eyeY: Float, val eyeZ: Float) {
    FIT_ISO("Iso", 1.85f, 1.45f, 1.85f),
    FRONT("Front", 0f, 0.65f, 2.5f),
    BACK("Back", 0f, 0.65f, -2.5f),
    LEFT("Left", -2.5f, 0.65f, 0f),
    RIGHT("Right", 2.5f, 0.65f, 0f),
    TOP("Top", 0f, 2.8f, 0.01f)
}

enum class UnitScaleMode(val label: String, val multiplier: Float) {
    AUTO("Auto Fit", 1.0f),
    MM("Small (0.5×)", 0.5f),
    CM("Medium (1.0×)", 1.0f),
    M("Large (2.0×)", 2.0f)
}

data class ModelViewerState(
    val isLoading: Boolean = true,
    val isLoaded: Boolean = false,
    val errorMessage: String? = null,
    val title: String = "",
    val filePath: String? = null,
    val formatLabel: String = "3D Model",
    val vertexCount: Int = 0,
    val triangleCount: Int = 0,
    val meshCount: Int = 0,
    val hasVertexColors: Boolean = false,
    val materialVariants: List<String> = emptyList(),
    val selectedVariantIndex: Int = 0,
    val animationNames: List<String> = emptyList(),
    val selectedAnimationIndex: Int = 0,
    val isAnimationPlaying: Boolean = true,
    val animationDurationSec: Float = 0f,
    val animationCurrentSec: Float = 0f,
    val isAnimationLooping: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val autoRotate: Boolean = false,
    val gyroEnabled: Boolean = false,
    val hasGyroSensor: Boolean = false,
    val showGrid: Boolean = true,
    val showShadows: Boolean = true,
    val backdropPreset: BackdropPreset = BackdropPreset.DARK_STUDIO,
    val iblIntensity: Float = 32_000f,
    val lightAngleDeg: Float = 45f,
    val unitScale: UnitScaleMode = UnitScaleMode.AUTO,
    val showChrome: Boolean = true,
    val playlist: List<Uri> = emptyList(),
    val currentIndex: Int = 0,
    val showEngineDownloadDialog: Boolean = false,
    val showInspectorSheet: Boolean = false,
    val showMetadataSheet: Boolean = false,
    val canOpenAsText: Boolean = false,
    val activeCameraPreset: CameraPreset = CameraPreset.FIT_ISO,
    val cameraResetToken: Int = 0
)
