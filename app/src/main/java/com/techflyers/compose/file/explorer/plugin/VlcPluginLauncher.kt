package com.techflyers.compose.file.explorer.plugin

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.techflyers.prism.plugin.api.PluginVlcContract
import com.techflyers.prism.plugin.api.PrismPlugin
import java.io.File

/**
 * Builds verified, explicit `PLAY_MEDIA` Intents targeting the companion `plugins/vlc` player APK
 * using `content://` URI grants (zero storage permissions in the plugin).
 */
object VlcPluginLauncher {
    data class PlaybackResult(
        val positionMs: Long,
        val durationMs: Long,
        val completed: Boolean
    )

    fun isTrustedPluginAvailable(context: Context): Boolean =
        HostPluginRegistry.inspect(context, PrismPlugin.VLC) is HostPluginRegistry.PluginInstallState.InstalledTrusted

    private fun ensureContentUri(context: Context, uri: Uri): Uri? = when (uri.scheme) {
        "content" -> uri
        "file" -> uri.path?.let { path ->
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", File(path))
            }.getOrNull()
        }
        else -> null
    }

    fun buildPlayIntent(
        context: Context,
        mediaUri: Uri,
        mimeType: String,
        title: String,
        startPositionMs: Long = 0L,
        subtitleUris: ArrayList<Uri> = arrayListOf()
    ): Intent? {
        val state = HostPluginRegistry.inspect(context, PrismPlugin.VLC)
        val trusted = state as? HostPluginRegistry.PluginInstallState.InstalledTrusted ?: return null
        val contentUri = ensureContentUri(context, mediaUri) ?: return null
        val contentSubs = ArrayList<Uri>(subtitleUris.mapNotNull { ensureContentUri(context, it) })
        val intent = Intent(PluginVlcContract.ACTION_PLAY_MEDIA).apply {
            setPackage(trusted.packageName)
            setDataAndType(contentUri, mimeType.ifBlank { "video/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            putExtra(PluginVlcContract.EXTRA_TITLE, title)
            putExtra(PluginVlcContract.EXTRA_START_POSITION_MS, startPositionMs.coerceAtLeast(0L))
            if (contentSubs.isNotEmpty()) {
                putParcelableArrayListExtra(PluginVlcContract.EXTRA_SUBTITLE_URIS, contentSubs)
                val clip = ClipData.newRawUri("media", contentUri)
                contentSubs.forEach { clip.addItem(ClipData.Item(it)) }
                clipData = clip
            }
        }
        return intent.takeIf { context.packageManager.resolveActivity(it, 0) != null }
    }

    fun parseResult(data: Intent?): PlaybackResult? {
        data ?: return null
        return PlaybackResult(
            positionMs = data.getLongExtra(PluginVlcContract.RESULT_EXTRA_POSITION_MS, 0L).coerceAtLeast(0L),
            durationMs = data.getLongExtra(PluginVlcContract.RESULT_EXTRA_DURATION_MS, 0L).coerceAtLeast(0L),
            completed = data.getBooleanExtra(PluginVlcContract.RESULT_EXTRA_COMPLETED, false)
        )
    }
}
