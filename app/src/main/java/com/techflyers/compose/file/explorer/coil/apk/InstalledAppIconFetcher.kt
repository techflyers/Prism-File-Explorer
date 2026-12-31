package com.techflyers.compose.file.explorer.coil.apk

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Coil model for an already-installed application icon. Uses [PackageManager.getApplicationIcon]
 * instead of parsing the APK zip archive on disk via `getPackageArchiveInfo`.
 */
data class InstalledAppIcon(
    val packageName: String,
    val fallbackApkPath: String = ""
)

class InstalledAppIconKeyer : Keyer<InstalledAppIcon> {
    override fun key(data: InstalledAppIcon, options: Options): String =
        "installed_app_icon:${data.packageName}"
}

class InstalledAppIconFetcher(
    private val data: InstalledAppIcon,
    private val context: Context,
    private val options: Options
) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val drawable: Drawable? = runCatching {
            pm.getApplicationIcon(data.packageName)
        }.getOrNull() ?: run {
            val path = data.fallbackApkPath
            if (path.isNotEmpty() && File(path).isFile) {
                pm.getPackageArchiveInfo(path, 0)?.applicationInfo?.apply {
                    sourceDir = path
                    publicSourceDir = path
                }?.loadIcon(pm)
            } else null
        }
        drawable ?: return@withContext null

        val image = if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            drawable.bitmap.asImage()
        } else {
            val targetSize = maxOf(
                drawable.intrinsicWidth.takeIf { it > 0 } ?: 144,
                drawable.intrinsicHeight.takeIf { it > 0 } ?: 144
            ).coerceIn(48, 192)
            val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, targetSize, targetSize)
            drawable.draw(canvas)
            bmp.asImage()
        }
        ImageFetchResult(
            image = image,
            isSampled = false,
            dataSource = DataSource.DISK
        )
    }

    class Factory : Fetcher.Factory<InstalledAppIcon> {
        override fun create(
            data: InstalledAppIcon,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = InstalledAppIconFetcher(data, options.context, options)
    }
}
