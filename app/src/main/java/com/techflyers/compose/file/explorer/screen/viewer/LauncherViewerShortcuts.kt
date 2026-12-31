package com.techflyers.compose.file.explorer.screen.viewer

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.ui.graphics.vector.ImageVector
import com.techflyers.compose.file.explorer.App
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.common.fromJson
import com.techflyers.compose.file.explorer.screen.main.MainActivity
import com.techflyers.compose.file.explorer.screen.preferences.misc.LauncherAlias
import com.techflyers.compose.file.explorer.screen.textEditor.TextEditorActivity
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.audio.AudioPlayerActivity
import com.techflyers.compose.file.explorer.screen.viewer.comic.ComicViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.djvu.DjvuViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.document.DocumentViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.epub.EpubViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.html.HtmlViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageEditorActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.latex.LatexViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.markdown.MarkdownViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.model3d.ModelViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfDocumentSessionManager
import com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.spreadsheet.SpreadsheetViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.text.TextViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerActivity
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.VideoEditorActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class ViewerShortcutItem(
    val id: String,
    val title: String,
    val shortLabel: String,
    val subtitle: String,
    val icon: ImageVector,
    @DrawableRes val shortcutIconRes: Int,
    val activityClass: Class<out Activity>,
    val pickerMimeTypes: Array<String>,
    val canOpenEmpty: Boolean = false
) {
    PDF(
        id = "pdf",
        title = "PDF Viewer",
        shortLabel = "PDF",
        subtitle = "Open PDF documents",
        icon = Icons.Rounded.PictureAsPdf,
        shortcutIconRes = R.drawable.ic_shortcut_pdf,
        activityClass = PdfViewerActivity::class.java,
        pickerMimeTypes = arrayOf("application/pdf")
    ),
    IMAGE(
        id = "image",
        title = "Image Viewer",
        shortLabel = "Images",
        subtitle = "JPG, PNG, WEBP, GIF, HEIF, SVG, RAW",
        icon = Icons.Rounded.Image,
        shortcutIconRes = R.drawable.ic_shortcut_image,
        activityClass = ImageViewerActivity::class.java,
        pickerMimeTypes = arrayOf("image/*")
    ),
    VIDEO(
        id = "video",
        title = "Video Player",
        shortLabel = "Videos",
        subtitle = "MP4, MKV, WEBM, MOV, AVI",
        icon = Icons.Rounded.VideoLibrary,
        shortcutIconRes = R.drawable.ic_shortcut_video,
        activityClass = VideoPlayerActivity::class.java,
        pickerMimeTypes = arrayOf("video/*")
    ),
    AUDIO(
        id = "audio",
        title = "Audio Player",
        shortLabel = "Audio",
        subtitle = "MP3, FLAC, WAV, M4A, OGG",
        icon = Icons.Rounded.AudioFile,
        shortcutIconRes = R.drawable.ic_shortcut_audio,
        activityClass = AudioPlayerActivity::class.java,
        pickerMimeTypes = arrayOf("audio/*")
    ),
    TEXT_EDITOR(
        id = "text_editor",
        title = "Text Editor",
        shortLabel = "Editor",
        subtitle = "Open editor directly",
        icon = Icons.Rounded.EditNote,
        shortcutIconRes = R.drawable.ic_shortcut_text,
        activityClass = TextEditorActivity::class.java,
        pickerMimeTypes = arrayOf("text/*"),
        canOpenEmpty = true
    ),
    TEXT_VIEWER(
        id = "text_viewer",
        title = "Text Viewer",
        shortLabel = "Text",
        subtitle = "TXT, LOG, JSON, XML, code files",
        icon = Icons.Rounded.Description,
        shortcutIconRes = R.drawable.ic_shortcut_text,
        activityClass = TextViewerActivity::class.java,
        pickerMimeTypes = arrayOf("text/*", "application/json", "application/xml")
    ),
    IMAGE_EDITOR(
        id = "image_editor",
        title = "Image Editor",
        shortLabel = "Edit Img",
        subtitle = "Crop, adjust, annotate & export images",
        icon = Icons.Rounded.Edit,
        shortcutIconRes = R.drawable.ic_shortcut_image,
        activityClass = ImageEditorActivity::class.java,
        pickerMimeTypes = arrayOf("image/*")
    ),
    VIDEO_EDITOR(
        id = "video_editor",
        title = "Video Editor",
        shortLabel = "Edit Vid",
        subtitle = "Trim, crop, filter & export videos/GIFs",
        icon = Icons.Rounded.Movie,
        shortcutIconRes = R.drawable.ic_shortcut_video,
        activityClass = VideoEditorActivity::class.java,
        pickerMimeTypes = arrayOf("video/*")
    ),
    DOCUMENT(
        id = "document",
        title = "Document Viewer",
        shortLabel = "Docs",
        subtitle = "DOCX, DOC, PPTX, PPT, ODT, RTF",
        icon = Icons.Rounded.Article,
        shortcutIconRes = R.drawable.ic_shortcut_doc,
        activityClass = DocumentViewerActivity::class.java,
        pickerMimeTypes = arrayOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.oasis.opendocument.text",
            "application/vnd.oasis.opendocument.presentation",
            "application/rtf",
            "text/rtf"
        )
    ),
    SPREADSHEET(
        id = "spreadsheet",
        title = "Spreadsheet Viewer",
        shortLabel = "Sheets",
        subtitle = "XLSX, XLS, CSV, TSV, ODS",
        icon = Icons.Rounded.TableChart,
        shortcutIconRes = R.drawable.ic_shortcut_doc,
        activityClass = SpreadsheetViewerActivity::class.java,
        pickerMimeTypes = arrayOf(
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.oasis.opendocument.spreadsheet",
            "text/csv",
            "text/tab-separated-values"
        )
    ),
    EPUB(
        id = "epub",
        title = "E-Book Reader",
        shortLabel = "E-Book",
        subtitle = "EPUB, MOBI, AZW3, FB2",
        icon = Icons.Rounded.MenuBook,
        shortcutIconRes = R.drawable.ic_shortcut_book,
        activityClass = EpubViewerActivity::class.java,
        pickerMimeTypes = arrayOf("application/epub+zip", "application/octet-stream", "*/*")
    ),
    COMIC(
        id = "comic",
        title = "Comic Viewer",
        shortLabel = "Comics",
        subtitle = "CBZ, CBR, CB7, CBT",
        icon = Icons.Rounded.AutoStories,
        shortcutIconRes = R.drawable.ic_shortcut_book,
        activityClass = ComicViewerActivity::class.java,
        pickerMimeTypes = arrayOf("application/vnd.comicbook+zip", "application/vnd.comicbook-rar", "*/*")
    ),
    DJVU(
        id = "djvu",
        title = "DjVu Viewer",
        shortLabel = "DjVu",
        subtitle = "DJVU, DJV documents",
        icon = Icons.Rounded.LibraryBooks,
        shortcutIconRes = R.drawable.ic_shortcut_book,
        activityClass = DjvuViewerActivity::class.java,
        pickerMimeTypes = arrayOf("image/vnd.djvu", "image/x-djvu", "*/*")
    ),
    MARKDOWN(
        id = "markdown",
        title = "Markdown Viewer",
        shortLabel = "Markdown",
        subtitle = "MD, Markdown files",
        icon = Icons.Rounded.Code,
        shortcutIconRes = R.drawable.ic_shortcut_text,
        activityClass = MarkdownViewerActivity::class.java,
        pickerMimeTypes = arrayOf("text/markdown", "text/x-markdown", "text/plain", "*/*")
    ),
    HTML(
        id = "html",
        title = "HTML Viewer",
        shortLabel = "HTML",
        subtitle = "HTML, HTM pages",
        icon = Icons.Rounded.Language,
        shortcutIconRes = R.drawable.ic_shortcut_text,
        activityClass = HtmlViewerActivity::class.java,
        pickerMimeTypes = arrayOf("text/html", "application/xhtml+xml")
    ),
    LATEX(
        id = "latex",
        title = "LaTeX Viewer",
        shortLabel = "LaTeX",
        subtitle = "TEX, LaTeX documents",
        icon = Icons.Rounded.Functions,
        shortcutIconRes = R.drawable.ic_shortcut_doc,
        activityClass = LatexViewerActivity::class.java,
        pickerMimeTypes = arrayOf("application/x-tex", "text/x-tex", "text/plain", "*/*")
    ),
    ARCHIVE(
        id = "archive",
        title = "Archive Viewer",
        shortLabel = "Archives",
        subtitle = "ZIP, RAR, 7Z, TAR, GZ, ISO",
        icon = Icons.Rounded.FolderZip,
        shortcutIconRes = R.drawable.ic_shortcut_archive,
        activityClass = ArchiveViewerActivity::class.java,
        pickerMimeTypes = arrayOf(
            "application/zip",
            "application/x-rar-compressed",
            "application/x-7z-compressed",
            "application/x-tar",
            "application/gzip",
            "*/*"
        )
    ),
    MODEL_3D(
        id = "model_3d",
        title = "3D Model Viewer",
        shortLabel = "3D",
        subtitle = "GLB, GLTF, OBJ, STL, PLY",
        icon = Icons.Rounded.ViewInAr,
        shortcutIconRes = R.drawable.ic_shortcut_3d,
        activityClass = ModelViewerActivity::class.java,
        pickerMimeTypes = arrayOf("model/*", "application/octet-stream", "*/*")
    );

    companion object {
        fun fromId(id: String?): ViewerShortcutItem? = entries.find { it.id == id }
    }
}

object LauncherViewerShortcuts {
    private const val PREFS_LAST_OPENED = "prism_viewer_last_opened_v1"
    const val SHORTCUT_ID_HUB = "shortcut_all_viewers"
    const val SHORTCUT_PREFIX_VIEWER = "shortcut_viewer_"
    const val MAX_FAVORITE_VIEWERS = 3
    val DEFAULT_FAVORITE_IDS = listOf(
        ViewerShortcutItem.PDF.id,
        ViewerShortcutItem.IMAGE.id,
        ViewerShortcutItem.VIDEO.id
    )

    data class LastOpenedEntry(
        val uri: String,
        val fileName: String?,
        val openedAt: Long
    )

    fun recordLastOpened(context: Context, viewer: ViewerShortcutItem, uri: Uri, fileName: String? = null) {
        val uriString = uri.toString()
        if (uriString.isBlank()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_LAST_OPENED, Context.MODE_PRIVATE)
        val obj = JSONObject().apply {
            put("uri", uriString)
            if (!fileName.isNullOrBlank()) put("fileName", fileName)
            put("openedAt", System.currentTimeMillis())
        }
        prefs.edit().putString(viewer.id, obj.toString()).apply()
    }

    fun recordLastOpenedForActivity(
        context: Context,
        activityClass: Class<*>,
        uri: Uri,
        fileName: String? = null
    ) {
        val viewer = ViewerShortcutItem.entries.firstOrNull { it.activityClass == activityClass } ?: return
        recordLastOpened(context, viewer, uri, fileName)
    }

    fun getLastOpenedEntry(context: Context, viewer: ViewerShortcutItem): LastOpenedEntry? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_LAST_OPENED, Context.MODE_PRIVATE)
        val raw = prefs.getString(viewer.id, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val uriStr = obj.optString("uri").takeIf { it.isNotBlank() } ?: return null
            LastOpenedEntry(
                uri = uriStr,
                fileName = obj.optString("fileName").takeIf { it.isNotBlank() },
                openedAt = obj.optLong("openedAt", 0L)
            )
        }.getOrNull()
    }

    fun clearLastOpened(context: Context, viewer: ViewerShortcutItem) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_LAST_OPENED, Context.MODE_PRIVATE)
        prefs.edit().remove(viewer.id).apply()
    }

    /**
     * Resolves the most recently opened valid URI for [viewer], clearing stale entries.
     * For PDF and Office document viewers, falls back to [PdfDocumentSessionManager] tabs/history
     * if no explicit last-opened entry exists yet.
     */
    suspend fun resolveValidLastOpenedUri(context: Context, viewer: ViewerShortcutItem): Uri? =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val entry = getLastOpenedEntry(appContext, viewer)
            if (entry != null) {
                if (PdfDocumentSessionManager.isUriAvailable(appContext, entry.uri)) {
                    val parsed = runCatching { Uri.parse(entry.uri) }.getOrNull()
                    if (parsed != null) return@withContext parsed
                } else {
                    clearLastOpened(appContext, viewer)
                }
            }

            if (viewer == ViewerShortcutItem.PDF || viewer == ViewerShortcutItem.DOCUMENT) {
                val wantOffice = viewer == ViewerShortcutItem.DOCUMENT
                PdfDocumentSessionManager.ensureLoaded(appContext)
                val candidates = buildList {
                    PdfDocumentSessionManager.openTabs.value
                        .filter { it.isOfficeConverted == wantOffice }
                        .sortedByDescending { it.openedAt }
                        .forEach { add(it.sourceUri) }
                    PdfDocumentSessionManager.closedHistory.value
                        .filter { it.isOfficeConverted == wantOffice }
                        .sortedByDescending { it.closedAt }
                        .forEach { add(it.sourceUri) }
                }.distinct()
                for (candidate in candidates) {
                    if (PdfDocumentSessionManager.isUriAvailable(appContext, candidate)) {
                        val parsed = runCatching { Uri.parse(candidate) }.getOrNull()
                        if (parsed != null) return@withContext parsed
                    }
                }
            }

            null
        }

    fun getFavoriteViewerIds(): List<String> {
        if (!App.isInitialized) return DEFAULT_FAVORITE_IDS
        val raw = App.globalClass.preferencesManager.launcherFavoriteViewerIdsJson
        if (raw.isBlank()) return DEFAULT_FAVORITE_IDS
        val parsed = fromJson<List<String>>(raw)
            ?.mapNotNull { id -> ViewerShortcutItem.fromId(id)?.id }
            ?.distinct()
            ?.take(MAX_FAVORITE_VIEWERS)
        return parsed ?: DEFAULT_FAVORITE_IDS
    }

    fun saveFavoriteViewerIds(context: Context, ids: List<String>) {
        val clean = ids.mapNotNull { ViewerShortcutItem.fromId(it)?.id }
            .distinct()
            .take(MAX_FAVORITE_VIEWERS)
        if (App.isInitialized) {
            App.globalClass.preferencesManager.launcherFavoriteViewerIdsJson = appJson.encodeToString(clean)
        }
        syncDynamicShortcuts(context)
    }

    private fun getActiveLauncherAliasComponent(context: Context): ComponentName {
        val alias = if (App.isInitialized && App.globalClass.preferencesManager.useCustomLauncherName) {
            LauncherAlias.fromId(App.globalClass.preferencesManager.customLauncherAliasId)
        } else {
            LauncherAlias.DEFAULT
        }
        return ComponentName(context, alias.componentClassName)
    }

    fun syncDynamicShortcuts(context: Context) {
        runCatching {
            val sm = context.getSystemService(ShortcutManager::class.java) ?: return
            val maxCount = sm.maxShortcutCountPerActivity.coerceAtLeast(1)
            val activeAlias = getActiveLauncherAliasComponent(context)
            val shortcuts = mutableListOf<ShortcutInfo>()

            val hubIntent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(MainActivity.EXTRA_OPEN_VIEWERS_HUB, true)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            shortcuts.add(
                ShortcutInfo.Builder(context, SHORTCUT_ID_HUB)
                    .setActivity(activeAlias)
                    .setShortLabel(context.getString(R.string.shortcut_all_viewers_short))
                    .setLongLabel(context.getString(R.string.shortcut_all_viewers_long))
                    .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_viewers))
                    .setRank(0)
                    .setIntent(hubIntent)
                    .build()
            )

            val maxFavorites = (maxCount - 1).coerceIn(0, MAX_FAVORITE_VIEWERS)
            val favorites = getFavoriteViewerIds()
                .mapNotNull { ViewerShortcutItem.fromId(it) }
                .take(maxFavorites)

            favorites.forEachIndexed { index, viewer ->
                val viewerIntent = Intent(context, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    putExtra(MainActivity.EXTRA_OPEN_VIEWER_ID, viewer.id)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                shortcuts.add(
                    ShortcutInfo.Builder(context, "$SHORTCUT_PREFIX_VIEWER${viewer.id}")
                        .setActivity(activeAlias)
                        .setShortLabel(viewer.shortLabel)
                        .setLongLabel(viewer.title)
                        .setIcon(Icon.createWithResource(context, viewer.shortcutIconRes))
                        .setRank(index + 1)
                        .setIntent(viewerIntent)
                        .build()
                )
            }

            sm.dynamicShortcuts = shortcuts
        }
    }

    fun pinViewerToHomeScreen(context: Context, viewer: ViewerShortcutItem) {
        val sm = context.getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) {
            Toast.makeText(context, "Pinned shortcuts are not supported by your launcher", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(MainActivity.EXTRA_OPEN_VIEWER_ID, viewer.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val info = ShortcutInfo.Builder(context, "pinned_${SHORTCUT_PREFIX_VIEWER}${viewer.id}")
            .setShortLabel(viewer.shortLabel)
            .setLongLabel(viewer.title)
            .setIcon(Icon.createWithResource(context, viewer.shortcutIconRes))
            .setIntent(intent)
            .build()
        sm.requestPinShortcut(info, null)
    }

    fun launchViewerWithUri(context: Context, viewer: ViewerShortcutItem, uri: Uri?) {
        if (uri == null) {
            if (viewer.canOpenEmpty) {
                runCatching {
                    val intent = Intent(context, viewer.activityClass).apply {
                        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
            }
            return
        }
        runCatching {
            val intent = Intent(context, viewer.activityClass).apply {
                action = Intent.ACTION_VIEW
                data = uri
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                if (uri.scheme == "file") {
                    uri.path?.let { putExtra("extra_file_path", it) }
                }
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "Could not open ${viewer.title}", Toast.LENGTH_SHORT).show()
        }
    }
}
