package com.techflyers.compose.file.explorer.screen.viewer.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.coil.image.MagickImageDecoder
import com.techflyers.compose.file.explorer.common.name
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider
import com.techflyers.compose.file.explorer.screen.preferences.constant.ImageDecoderMode
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickDownloadDialog
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import com.techflyers.compose.file.explorer.screen.viewer.image.misc.ImageErrorPolicy
import com.techflyers.compose.file.explorer.screen.viewer.image.ui.ImageEditorScreen
import com.techflyers.compose.file.explorer.screen.viewer.image.ui.ImageOpenErrorDialog
import com.techflyers.compose.file.explorer.screen.viewer.image.ui.detectUnreadableOrEmptyImageError
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private const val TAG = "ImageEditorActivity"

private data class PendingSaveRequest(
    val bitmap: Bitmap,
    val overwrite: Boolean,
    val filename: String,
    val formatExtension: String
)

class ImageEditorActivity : ViewerActivity() {

    override fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance {
        return ImageViewerInstance(uri, uid)
    }

    override fun onReady(instance: ViewerInstance) {
        val uri = instance.uri
        val extraPath = intent.getStringExtra("extra_file_path")
        val preferMagickExtra = intent.getBooleanExtra("extra_prefer_magick", false)

        setContent {
            FileExplorerTheme {
                androidx.compose.runtime.SideEffect {
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                        .isAppearanceLightStatusBars = false
                }
                SafeSurface(enableStatusBarsPadding = false) {
                    ImageEditorHost(
                        uri = uri,
                        extraPath = extraPath,
                        preferMagickExtra = preferMagickExtra,
                        onFinish = { finish() }
                    )
                }
            }
        }
    }

    @Composable
    private fun ImageEditorHost(
        uri: Uri,
        extraPath: String?,
        preferMagickExtra: Boolean,
        onFinish: () -> Unit
    ) {
        val scope = rememberCoroutineScope()
        val prefs = globalClass.preferencesManager
        val imageDecoderMode = remember { ImageDecoderMode.fromOrdinal(prefs.imageDecoderMode) }
        val magickFallbackPolicy = remember { prefs.magickFallbackPolicy }

        val resolvedName = remember(uri, extraPath) {
            extraPath?.let { File(it).name } ?: uri.name ?: "image.jpg"
        }
        val sourceExtension = remember(resolvedName) {
            resolvedName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        }
        val defaultBaseName = remember(resolvedName) {
            val base = resolvedName.substringBeforeLast('.').ifBlank { "edited_image" }
            "${base}_edited"
        }

        var loadedBitmap by remember { mutableStateOf<Bitmap?>(null) }
        var decodedWithMagick by remember { mutableStateOf(false) }
        var isLoading by remember { mutableStateOf(true) }
        var isSaving by remember { mutableStateOf(false) }
        var loadError by remember { mutableStateOf<String?>(null) }
        var forceMagickLoad by remember { mutableStateOf(preferMagickExtra || imageDecoderMode == ImageDecoderMode.MAGICK) }
        var bypassMagickLoad by remember { mutableStateOf(false) }
        var loadAttemptNonce by remember { mutableIntStateOf(0) }

        var showMagickDownloadDialog by remember { mutableStateOf(false) }
        var magickDialogReason by remember { mutableStateOf<String?>(null) }
        var magickDownloadCallback by remember { mutableStateOf<(() -> Unit)?>(null) }
        var pendingSave by remember { mutableStateOf<PendingSaveRequest?>(null) }
        var autoPromptedOnOpen by remember { mutableStateOf(false) }

        LaunchedEffect(uri, forceMagickLoad, bypassMagickLoad, loadAttemptNonce) {
            isLoading = true
            loadError = null
            val shouldTryMagickFirst = forceMagickLoad && !bypassMagickLoad

            var detectedEmpty = false
            val (bmp, usedMagick, err) = withContext(Dispatchers.IO) {
                try {
                    val preflightErr = detectUnreadableOrEmptyImageError(this@ImageEditorActivity, uri, extraPath)
                    if (preflightErr != null) {
                        detectedEmpty = preflightErr.contains("empty (0 bytes)", ignoreCase = true)
                        return@withContext Triple(null, false, preflightErr)
                    }

                    if (shouldTryMagickFirst) {
                        if (MagickEngine.isEngineAvailable(this@ImageEditorActivity)) {
                            val magickBmp = MagickEngine.decodeToBitmap(
                                context = this@ImageEditorActivity,
                                uri = uri,
                                explicitPath = extraPath,
                                maxDimension = 4096
                            )?.bitmap?.let { ensureMutableArgb(it) }
                            if (magickBmp != null) {
                                return@withContext Triple(magickBmp, true, null)
                            }
                            if (imageDecoderMode == ImageDecoderMode.MAGICK && !preferMagickExtra) {
                                val builtInBmp = loadBitmapBuiltIn(this@ImageEditorActivity, uri)
                                if (builtInBmp != null) {
                                    return@withContext Triple(builtInBmp, false, null)
                                }
                            }
                            return@withContext Triple(
                                null,
                                false,
                                ImageErrorPolicy.formatReadableError(
                                    MagickEngine.lastErrorFor(uri = uri, explicitPath = extraPath)
                                        ?: "ImageMagick could not decode this image for editing."
                                )
                            )
                        } else if (magickFallbackPolicy != 2) {
                            return@withContext Triple(null, false, "__NEED_MAGICK__")
                        }
                    }

                    // Built-in Android / Coil path first
                    val builtIn = loadBitmapBuiltIn(this@ImageEditorActivity, uri)
                    if (builtIn != null) {
                        return@withContext Triple(builtIn, false, null)
                    }

                    if (imageDecoderMode != ImageDecoderMode.BUILTIN) {
                        if (MagickEngine.isEngineAvailable(this@ImageEditorActivity) && magickFallbackPolicy != 2) {
                            val fallbackBmp = MagickEngine.decodeToBitmap(
                                context = this@ImageEditorActivity,
                                uri = uri,
                                explicitPath = extraPath,
                                maxDimension = 4096
                            )?.bitmap?.let { ensureMutableArgb(it) }
                            if (fallbackBmp != null) {
                                return@withContext Triple(fallbackBmp, true, null)
                            }
                            MagickEngine.lastErrorFor(uri = uri, explicitPath = extraPath)?.let { nativeErr ->
                                return@withContext Triple(
                                    null,
                                    false,
                                    ImageErrorPolicy.formatReadableError(nativeErr)
                                )
                            }
                        }
                        return@withContext Triple(
                            null,
                            false,
                            "Built-in decoder could not open ${if (sourceExtension.isNotEmpty()) ".$sourceExtension" else "this image"}."
                        )
                    }
                    Triple(null, false, "Built-in decoder could not open this image.")
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    Log.w(TAG, "Failed to open image in editor", t)
                    Triple(null, false, ImageErrorPolicy.formatReadableError(t.message))
                }
            }

            if (bmp != null) {
                loadedBitmap = bmp
                decodedWithMagick = usedMagick
                isLoading = false
                loadError = null
            } else if (err == "__NEED_MAGICK__") {
                isLoading = false
                loadError = "ImageMagick engine is required to open this format."
                if (!autoPromptedOnOpen) {
                    autoPromptedOnOpen = true
                    magickDialogReason = "ImageMagick SW engine is configured to open this image."
                    magickDownloadCallback = {
                        forceMagickLoad = true
                        bypassMagickLoad = false
                        loadAttemptNonce++
                    }
                    showMagickDownloadDialog = true
                }
            } else {
                isLoading = false
                val readableErr = ImageErrorPolicy.formatReadableError(err, isEmptyFile = detectedEmpty)
                loadError = readableErr
                val shouldPrompt = ImageErrorPolicy.shouldPromptMagickDownload(
                    extension = sourceExtension,
                    isEmptyFile = detectedEmpty,
                    isMagickInstalled = MagickEngine.isEngineAvailable(this@ImageEditorActivity),
                    magickFallbackPolicy = magickFallbackPolicy,
                    explicitMagickRequested = false
                )
                if (imageDecoderMode != ImageDecoderMode.BUILTIN &&
                    shouldPrompt &&
                    !autoPromptedOnOpen
                ) {
                    autoPromptedOnOpen = true
                    magickDialogReason = readableErr
                    magickDownloadCallback = {
                        forceMagickLoad = true
                        bypassMagickLoad = false
                        loadAttemptNonce++
                    }
                    showMagickDownloadDialog = true
                }
            }
        }

        fun executeSave(request: PendingSaveRequest) {
            scope.launch {
                isSaving = true
                val (success, errorMsg) = withContext(Dispatchers.IO) {
                    try {
                        saveEditedBitmap(
                            context = this@ImageEditorActivity,
                            bitmap = request.bitmap,
                            uri = uri,
                            extraPath = extraPath,
                            overwrite = request.overwrite,
                            filename = request.filename,
                            requestedFormatExt = request.formatExtension,
                            sourceExtension = sourceExtension,
                            preferMagick = decodedWithMagick || imageDecoderMode == ImageDecoderMode.MAGICK
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "Save failed", e)
                        Pair(false, e.message ?: "Unknown error")
                    }
                }
                isSaving = false
                if (success) {
                    showMsg(if (request.overwrite) "Changes saved!" else "Saved as \"$errorMsg\"!")
                    onFinish()
                } else {
                    showMsg("Failed to save: $errorMsg")
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
        ) {
            val readyBmp = loadedBitmap
            when {
                readyBmp != null -> {
                    ImageEditorScreen(
                        originalBitmap = readyBmp,
                        initialUseMagickEngine = decodedWithMagick || imageDecoderMode == ImageDecoderMode.MAGICK,
                        defaultFilename = defaultBaseName,
                        originalExtension = sourceExtension.ifBlank { "jpg" },
                        onRequestMagickDownload = { reason, onReady ->
                            magickDialogReason = reason
                            magickDownloadCallback = onReady
                            showMagickDownloadDialog = true
                        },
                        onSave = { editedBitmap, overwrite, filename, formatExt ->
                            val effectiveExt = if (overwrite) {
                                sourceExtension.ifBlank { "jpg" }
                            } else {
                                formatExt.lowercase(Locale.ROOT).ifBlank { sourceExtension.ifBlank { "jpg" } }
                            }
                            if (MagickEngine.requiresMagickForSaving(effectiveExt) &&
                                !MagickEngine.isEngineAvailable(this@ImageEditorActivity)
                            ) {
                                pendingSave = PendingSaveRequest(editedBitmap, overwrite, filename, effectiveExt)
                                magickDialogReason = if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
                                    "Encoding .$effectiveExt requires the on-demand ImageMagick engine."
                                } else {
                                    "Encoding .$effectiveExt requires the ImageMagick companion plugin."
                                }
                                magickDownloadCallback = {
                                    pendingSave?.let { req ->
                                        pendingSave = null
                                        executeSave(req)
                                    }
                                }
                                showMagickDownloadDialog = true
                            } else {
                                executeSave(PendingSaveRequest(editedBitmap, overwrite, filename, effectiveExt))
                            }
                        },
                        onCancel = onFinish
                    )
                }

                isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Loading image for editing…",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                else -> {
                    Box(modifier = Modifier.fillMaxSize())
                }
            }

            if (loadError != null && !isLoading && !showMagickDownloadDialog) {
                ImageOpenErrorDialog(
                    message = loadError,
                    onClose = onFinish
                )
            }

            if (isSaving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text("Saving image…", color = Color.White)
                    }
                }
            }

            if (showMagickDownloadDialog) {
                val activePendingSave = pendingSave
                MagickDownloadDialog(
                    errorSummary = magickDialogReason,
                    secondaryFallbackLabel = when {
                        activePendingSave != null -> "Save as PNG instead"
                        forceMagickLoad && loadedBitmap == null -> "Try Built-in Decoder"
                        else -> null
                    },
                    onSecondaryFallback = when {
                        activePendingSave != null -> {
                            {
                                showMagickDownloadDialog = false
                                pendingSave = null
                                executeSave(
                                    activePendingSave.copy(
                                        overwrite = false,
                                        formatExtension = "png"
                                    )
                                )
                            }
                        }
                        forceMagickLoad && loadedBitmap == null -> {
                            {
                                showMagickDownloadDialog = false
                                bypassMagickLoad = true
                                loadAttemptNonce++
                            }
                        }
                        else -> null
                    },
                    onInstalledReady = {
                        showMagickDownloadDialog = false
                        val cb = magickDownloadCallback
                        magickDownloadCallback = null
                        cb?.invoke()
                    },
                    onDismiss = {
                        showMagickDownloadDialog = false
                        pendingSave = null
                        magickDownloadCallback = null
                        if (forceMagickLoad && loadedBitmap == null) {
                            bypassMagickLoad = true
                            loadAttemptNonce++
                        }
                    }
                )
            }
        }
    }

    private suspend fun loadBitmapBuiltIn(context: Context, uri: Uri): Bitmap? {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                BitmapFactory.decodeStream(inputStream, null, bounds)
            }
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                var sampleSize = 1
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxDim / sampleSize > 4096) {
                    sampleSize *= 2
                }
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inMutable = true
                    }
                    BitmapFactory.decodeStream(inputStream, null, options)?.let { return ensureMutableArgb(it) }
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.w(TAG, "BitmapFactory decode failed, falling back to Coil", t)
        }
        return try {
            val request = ImageRequest.Builder(context)
                .data(uri)
                .allowHardware(false)
                .apply {
                    extras[MagickImageDecoder.BYPASS_MAGICK_KEY] = true
                }
                .build()
            val result = SingletonImageLoader.get(context).execute(request)
            result.image?.let { img ->
                val w = img.width
                val h = img.height
                if (w <= 0 || h <= 0) return@let null
                val scale = minOf(1f, 4096f / maxOf(w, h))
                val targetW = (w * scale).toInt().coerceAtLeast(1)
                val targetH = (h * scale).toInt().coerceAtLeast(1)
                ensureMutableArgb(img.toBitmap(targetW, targetH))
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.w(TAG, "Built-in Coil decode failed", t)
            null
        }
    }

    private fun ensureMutableArgb(bmp: Bitmap): Bitmap {
        return if (bmp.isMutable && bmp.config == Bitmap.Config.ARGB_8888) {
            bmp
        } else {
            bmp.copy(Bitmap.Config.ARGB_8888, true) ?: bmp
        }
    }

    private suspend fun saveEditedBitmap(
        context: Context,
        bitmap: Bitmap,
        uri: Uri,
        extraPath: String?,
        overwrite: Boolean,
        filename: String,
        requestedFormatExt: String,
        sourceExtension: String,
        preferMagick: Boolean
    ): Pair<Boolean, String> {
        if (overwrite) {
            if (extraPath != null) {
                return saveBitmapToFile(context, bitmap, extraPath, preferMagick)
            }
            return saveBitmapToUri(context, bitmap, uri, sourceExtension, preferMagick)
        }
        return saveBitmapAsCopy(context, bitmap, extraPath, filename, requestedFormatExt, preferMagick)
    }

    private fun flattenAlphaToWhite(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val whiteBitmap = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(whiteBitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return whiteBitmap
    }

    private fun nativeCompressFormatFor(ext: String): Bitmap.CompressFormat? = when (ext.lowercase(Locale.ROOT)) {
        "png" -> Bitmap.CompressFormat.PNG
        "webp" -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        "jpg", "jpeg", "jpe", "jfif" -> Bitmap.CompressFormat.JPEG
        else -> null
    }

    private suspend fun saveBitmapToFile(
        context: Context,
        bitmap: Bitmap,
        path: String,
        preferMagick: Boolean
    ): Pair<Boolean, String> {
        return try {
            val realPath = normalizeStoragePath(path)
            val file = File(realPath)
            if (!file.exists()) {
                file.parentFile?.mkdirs()
            }
            val ext = file.extension.lowercase(Locale.ROOT)
            val nativeFormat = nativeCompressFormatFor(ext)

            if (nativeFormat != null && (!preferMagick || !MagickEngine.isEngineAvailable(context))) {
                val toCompress = if (nativeFormat == Bitmap.CompressFormat.JPEG) flattenAlphaToWhite(bitmap) else bitmap
                val compressed = try {
                    FileOutputStream(file).use { out -> toCompress.compress(nativeFormat, 95, out) }
                } finally {
                    if (toCompress !== bitmap) toCompress.recycle()
                }
                if (compressed) {
                    MediaScannerConnection.scanFile(context, arrayOf(realPath), null, null)
                    StorageProvider.notifyFileMutated(file)
                    return Pair(true, file.name)
                }
            }

            if (MagickEngine.isEngineAvailable(context)) {
                val res = MagickEngine.encodeBitmapToFile(
                    context = context,
                    bitmap = bitmap,
                    destFile = file,
                    formatHint = ext.ifBlank { null },
                    quality = 95
                )
                if (res.success) {
                    MediaScannerConnection.scanFile(context, arrayOf(realPath), null, null)
                    StorageProvider.notifyFileMutated(file)
                    return Pair(true, file.name)
                }
                return Pair(false, res.error ?: "ImageMagick encoding failed")
            }

            if (nativeFormat == null) {
                return Pair(false, "ImageMagick engine is required to save .$ext files")
            }
            Pair(false, "Compression failed")
        } catch (e: Exception) {
            Log.e(TAG, "saveBitmapToFile failed for $path", e)
            Pair(false, e.message ?: "IO error")
        }
    }

    private fun normalizeStoragePath(path: String): String {
        return when {
            path.startsWith("/storage_root/storage") -> path.removePrefix("/storage_root")
            path.startsWith("/storage_root") -> path.removePrefix("/storage_root")
            else -> path
        }
    }

    private suspend fun saveBitmapToUri(
        context: Context,
        bitmap: Bitmap,
        uri: Uri,
        sourceExt: String,
        preferMagick: Boolean
    ): Pair<Boolean, String> {
        return try {
            val type = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            val ext = sourceExt.ifBlank {
                when {
                    type.contains("png") -> "png"
                    type.contains("webp") -> "webp"
                    type.contains("tiff") -> "tiff"
                    type.contains("bmp") -> "bmp"
                    type.contains("gif") -> "gif"
                    else -> "jpg"
                }
            }
            val nativeFormat = nativeCompressFormatFor(ext)
            if (nativeFormat != null && (!preferMagick || !MagickEngine.isEngineAvailable(context))) {
                val toCompress = if (nativeFormat == Bitmap.CompressFormat.JPEG) flattenAlphaToWhite(bitmap) else bitmap
                val out = context.contentResolver.openOutputStream(uri, "wt")
                    ?: return Pair(false, "Could not open output stream for URI")
                val compressed = try {
                    out.use { toCompress.compress(nativeFormat, 95, it) }
                } finally {
                    if (toCompress !== bitmap) toCompress.recycle()
                }
                if (compressed) {
                    StorageProvider.notifyUriMutated(context, uri)
                    return Pair(true, ext)
                }
            }
            if (MagickEngine.isEngineAvailable(context)) {
                val res = MagickEngine.encodeBitmapToUri(context, bitmap, uri, ext, quality = 95)
                if (res.success) {
                    StorageProvider.notifyUriMutated(context, uri)
                    return Pair(true, ext)
                }
                return Pair(false, res.error ?: "ImageMagick URI write failed")
            }
            Pair(false, "Unsupported URI save format .$ext")
        } catch (e: Exception) {
            Log.e(TAG, "saveBitmapToUri failed", e)
            Pair(false, e.message ?: "URI write error")
        }
    }

    private suspend fun saveBitmapAsCopy(
        context: Context,
        bitmap: Bitmap,
        originalPath: String?,
        customName: String,
        extension: String,
        preferMagick: Boolean
    ): Pair<Boolean, String> {
        return try {
            val normalizedPath = originalPath?.let { normalizeStoragePath(it) }
            val originalFile = normalizedPath?.let { File(it) }
            val parentDir = originalFile?.parentFile
                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            if (!parentDir.exists()) parentDir.mkdirs()

            val ext = extension.lowercase(Locale.ROOT).ifBlank { "jpg" }
            val baseName = customName.ifBlank {
                val nameWithoutExtension = originalFile?.nameWithoutExtension ?: "edited_image"
                "${nameWithoutExtension}_edited"
            }

            var targetFile = File(parentDir, "$baseName.$ext")
            if (customName.isBlank()) {
                var counter = 1
                while (targetFile.exists()) {
                    targetFile = File(parentDir, "${baseName}_$counter.$ext")
                    counter++
                }
            }

            val nativeFormat = nativeCompressFormatFor(ext)
            if (nativeFormat != null && (!preferMagick || !MagickEngine.isEngineAvailable(context))) {
                val toCompress = if (nativeFormat == Bitmap.CompressFormat.JPEG) flattenAlphaToWhite(bitmap) else bitmap
                val compressed = try {
                    FileOutputStream(targetFile).use { out -> toCompress.compress(nativeFormat, 95, out) }
                } finally {
                    if (toCompress !== bitmap) toCompress.recycle()
                }
                if (compressed) {
                    MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), null, null)
                    StorageProvider.notifyFileMutated(targetFile)
                    return Pair(true, targetFile.name)
                }
            }

            if (MagickEngine.isEngineAvailable(context)) {
                val res = MagickEngine.encodeBitmapToFile(
                    context = context,
                    bitmap = bitmap,
                    destFile = targetFile,
                    formatHint = ext,
                    quality = 95
                )
                if (res.success) {
                    MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), null, null)
                    StorageProvider.notifyFileMutated(targetFile)
                    return Pair(true, targetFile.name)
                }
                targetFile.delete()
                return Pair(false, res.error ?: "ImageMagick encoding failed")
            }

            targetFile.delete()
            Pair(false, "Compression failed for .$ext")
        } catch (e: Exception) {
            Log.e(TAG, "saveBitmapAsCopy failed", e)
            Pair(false, e.message ?: "Copy error")
        }
    }
}
