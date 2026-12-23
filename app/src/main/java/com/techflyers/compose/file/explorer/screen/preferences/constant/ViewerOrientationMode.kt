package com.techflyers.compose.file.explorer.screen.preferences.constant

import android.content.pm.ActivityInfo

enum class ViewerOrientationMode(val value: String, val label: String) {
    AUTO_SENSOR("auto_sensor", "Auto-rotate (sensor)"),
    USE_SYSTEM("use_system", "Use system orientation"),
    PORTRAIT("portrait", "Portrait"),
    LANDSCAPE("landscape", "Landscape");

    fun toRequestedOrientation(): Int = when (this) {
        AUTO_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        USE_SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_USER
        PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    companion object {
        fun fromValue(value: String): ViewerOrientationMode =
            entries.firstOrNull { it.value == value } ?: AUTO_SENSOR
    }
}
