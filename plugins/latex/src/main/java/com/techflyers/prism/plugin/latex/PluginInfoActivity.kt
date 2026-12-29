package com.techflyers.prism.plugin.latex

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

class PluginInfoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hasBinary = File(applicationInfo.nativeLibraryDir, "libtectonic.so").let { it.isFile && it.canExecute() }
        val status = if (hasBinary) "Ready (libtectonic.so bundled)" else "Native binary not bundled (run build-native.sh)"
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(TextView(this@PluginInfoActivity).apply {
                text = "Prism LaTeX Plugin (${BuildConfig.ENGINE_VERSION})"
                textSize = 20f
            })
            addView(TextView(this@PluginInfoActivity).apply {
                text = "Status: $status\nFlavor: ${BuildConfig.DISTRIBUTION_FLAVOR}\nPackage: $packageName\n\nOpen a .tex file in Prism+ to compile."
                setPadding(0, 24, 0, 0)
            })
        }
        setContentView(view)
    }
}
