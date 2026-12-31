package com.techflyers.compose.file.explorer.common

import android.view.ViewGroup
import android.webkit.WebView

/**
 * Releases Chromium/WebView native memory, listeners, and parent attachment cleanly.
 */
fun WebView.destroySafely() {
    runCatching {
        stopLoading()
        webChromeClient = null
        clearHistory()
        onPause()
        loadUrl("about:blank")
        (parent as? ViewGroup)?.removeView(this)
        removeAllViews()
        destroy()
    }
}
