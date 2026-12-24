package com.techflyers.prism.plugin.office

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

class PluginInfoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hasLo = File(applicationInfo.nativeLibraryDir, "liblo-native-code.so").isFile &&
            try {
                assets.open("program/fundamentalrc").use { it.read() >= 0 }
            } catch (_: Throwable) {
                false
            }
        val status = if (hasLo) "Ready (LibreOffice runtime bundled)" else "Native runtime not bundled (run build-native.sh)"
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(TextView(this@PluginInfoActivity).apply {
                text = "Prism Office Plugin (${BuildConfig.ENGINE_VERSION})"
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
