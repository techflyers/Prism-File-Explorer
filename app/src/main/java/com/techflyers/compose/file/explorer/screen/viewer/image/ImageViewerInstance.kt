package com.techflyers.compose.file.explorer.screen.viewer.image

import android.net.Uri
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueSession

class ImageViewerInstance(
    override val uri: Uri,
    override val id: String,
    /** Ordered image URIs for swipe (context list or folder siblings). Always includes [uri]. */
    val imageList: List<Uri> = listOf(uri),
    /** Absolute paths parallel to [imageList] when available (for stable indexing). */
    val imagePaths: List<String> = emptyList(),
    /** Index of the originally opened image. */
    val initialIndex: Int = 0,
    /** Explicit request to use ImageMagick for this viewer session. */
    val preferMagick: Boolean = false,
    /** Optional universal mixed-media queue session from the originating FilesTab/Recents list. */
    val mediaQueueSession: MediaQueueSession? = null,
    val mediaQueueInitialIndex: Int = 0,
) : ViewerInstance {
    /** Persists brightness across configuration changes (autorotate). */
    var savedScreenBrightness: Float? = null

    /** Persists view lock state across configuration changes. */
    var savedViewLocked: Boolean = false
    var savedRotationAngle: Float = 0f
    var savedRawRotationAngle: Float = 0f
    var savedLockedZoomFactor: Float = 1f
    var savedLockedCentroidX: Float? = null
    var savedLockedCentroidY: Float? = null
    var savedBackgroundColorIndex: Int = 0
    var savedSuppressAutoplayRealPage: Int = -1

    override val retainAcrossConfigChanges: Boolean
        get() = true

    override fun onClose() {
    }
}
