package com.techflyers.prism.plugin.magick

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

class PluginInfoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val nativeDir = File(applicationInfo.nativeLibraryDir)
        val hasBridge = File(nativeDir, "libprism_magick.so").isFile
        val hasStaticCoders = hasBridge &&
            runCatching { System.loadLibrary("prism_magick") }.isSuccess &&
            runCatching { MagickNativeBridge.nativeIsStaticLinked() }.getOrDefault(false)
        val hasDynamicCoders = File(nativeDir, "libmagickwand-7.so").isFile
        val status = when {
            hasStaticCoders -> "Ready (static ImageMagick coders bundled)"
            hasBridge && hasDynamicCoders -> "Ready (dynamic ImageMagick coders bundled)"
            hasBridge -> "JNI bridge compiled; run build-native.sh to bundle static ImageMagick coders"
            else -> "Native library missing"
        }
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(TextView(this@PluginInfoActivity).apply {
                text = "Prism ImageMagick Plugin (${BuildConfig.ENGINE_VERSION})"
                textSize = 20f
            })
            addView(TextView(this@PluginInfoActivity).apply {
                text = "Status: $status\nPermissions: None\nFlavor: ${BuildConfig.DISTRIBUTION_FLAVOR}\nPackage: $packageName"
                setPadding(0, 24, 0, 0)
            })
        }
        setContentView(view)
    }
}
