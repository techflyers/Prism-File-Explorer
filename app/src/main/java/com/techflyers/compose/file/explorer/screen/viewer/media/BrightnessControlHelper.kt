package com.techflyers.compose.file.explorer.screen.viewer.media

import android.app.Activity
import android.content.Context
import android.provider.Settings
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * Shared brightness gesture math and optional system-brightness (`WRITE_SETTINGS`) control
 * for Image Viewer and Video Player.
 *
 * When system brightness control is enabled and granted, writes directly to
 * `Settings.System.SCREEN_BRIGHTNESS` (1..255) and leaves `window.attributes.screenBrightness`
 * at `BRIGHTNESS_OVERRIDE_NONE` (`-1f`) so Android's system slider and OEM peak/Extra Brightness
 * modes apply cleanly.
 */
object BrightnessControlHelper {
    const val DRAG_SENSITIVITY = 1.35f
    const val MAX_SNAP_THRESHOLD = 0.985f
    const val MIN_MANUAL_BRIGHTNESS = 0.01f

    data class BrightnessStepResult(
        val appliedValue: Float,
        val isAutomatic: Boolean,
        val hudFraction: Float
    )

    fun computeNextBrightness(
        baseBrightness: Float,
        deltaFraction: Float,
        systemBrightness: Float,
        wasAutomatic: Boolean,
        reachedAutoDuringGesture: Boolean
    ): BrightnessStepResult {
        if (wasAutomatic && reachedAutoDuringGesture && deltaFraction >= 0f) {
            return BrightnessStepResult(
                appliedValue = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                isAutomatic = true,
                hudFraction = systemBrightness.coerceIn(0f, 1f)
            )
        }

        val safeBase = if (wasAutomatic) systemBrightness else baseBrightness
        val rawNext = safeBase - (deltaFraction * DRAG_SENSITIVITY)
        if (rawNext < 0f) {
            return BrightnessStepResult(
                appliedValue = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                isAutomatic = true,
                hudFraction = systemBrightness.coerceIn(0f, 1f)
            )
        }
        val clamped = when {
            rawNext >= MAX_SNAP_THRESHOLD -> 1.0f
            rawNext <= MIN_MANUAL_BRIGHTNESS -> MIN_MANUAL_BRIGHTNESS
            else -> rawNext
        }
        return BrightnessStepResult(
            appliedValue = clamped,
            isAutomatic = false,
            hudFraction = clamped
        )
    }

    fun toSystemBrightnessInt(fraction: Float): Int =
        (fraction.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(1, 255)

    fun canWriteSystemBrightness(context: Context, enabledByPref: Boolean): Boolean =
        enabledByPref && runCatching { Settings.System.canWrite(context) }.getOrDefault(false)

    fun readSystemBrightnessFraction(context: Context): Float =
        try {
            (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f)
                .coerceIn(0f, 1f)
        } catch (_: Exception) {
            0.5f
        }

    fun isSystemBrightnessAutomatic(context: Context): Boolean =
        try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE
            ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        } catch (_: Exception) {
            false
        }

    fun applyBrightness(
        activity: Activity,
        step: BrightnessStepResult,
        useSystemBrightness: Boolean
    ): Boolean {
        val lp = activity.window.attributes
        if (canWriteSystemBrightness(activity, useSystemBrightness)) {
            val wrote = try {
                val cr = activity.contentResolver
                if (step.isAutomatic) {
                    Settings.System.putInt(
                        cr,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                    )
                } else {
                    Settings.System.putInt(
                        cr,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(
                        cr,
                        Settings.System.SCREEN_BRIGHTNESS,
                        toSystemBrightnessInt(step.appliedValue)
                    )
                }
            } catch (_: Exception) {
                false
            }
            if (wrote) {
                if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    activity.window.attributes = lp
                }
                return true
            }
        }
        lp.screenBrightness = step.appliedValue
        activity.window.attributes = lp
        return false
    }
}
