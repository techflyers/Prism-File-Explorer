package com.techflyers.prism.plugin.vlc

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView

class PluginInfoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(TextView(this@PluginInfoActivity).apply {
                text = "Prism LibVLC Plugin (${BuildConfig.ENGINE_VERSION})"
                textSize = 20f
            })
            addView(TextView(this@PluginInfoActivity).apply {
                text = "Status: Ready (headless LibVLC service bundled)\nPermissions: WAKE_LOCK only\nFlavor: ${BuildConfig.DISTRIBUTION_FLAVOR}\nPackage: $packageName\n\nSwitch decoder to LibVLC in Prism+ to use."
                setPadding(0, 24, 0, 0)
            })
        }
        setContentView(view)
    }
}
