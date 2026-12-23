package com.techflyers.compose.file.explorer.screen.viewer

import android.net.Uri

interface ViewerInstance {
    val uri: Uri
    val id: String

    val retainAcrossConfigChanges: Boolean
        get() = false

    fun onClose()
}