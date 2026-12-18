package com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.StickerOverlayItem
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.TextFontStyle
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.TextOverlayItem
import java.io.File
import kotlin.math.ceil

/**
 * Builds Media3 [OverlayEffect] instances from timed text titles, emoji stickers,
 * and PNG/JPG image watermarks.
 */
@OptIn(UnstableApi::class)
object OverlayBitmapRenderer {

    private val transparentPixel: Bitmap by lazy {
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
        }
    }

    fun buildOverlayEffect(
        textOverlays: List<TextOverlayItem>,
        stickerOverlays: List<StickerOverlayItem>,
        timeOffsetMs: Long = 0L
    ): OverlayEffect? {
        if (textOverlays.isEmpty() && stickerOverlays.isEmpty()) return null
        val overlays = buildList {
            textOverlays.forEach { item ->
                add(createTextOverlay(item, timeOffsetMs))
            }
            stickerOverlays.forEach { item ->
                add(createStickerOverlay(item, timeOffsetMs))
            }
        }
        return if (overlays.isEmpty()) null else OverlayEffect(overlays)
    }

    private fun createTextOverlay(item: TextOverlayItem, timeOffsetMs: Long): BitmapOverlay {
        val renderedBitmap = renderTextToBitmap(item)
        val ndcX = (item.xNorm * 2f - 1f).coerceIn(-1f, 1f)
        val ndcY = (1f - item.yNorm * 2f).coerceIn(-1f, 1f)

        val visibleSettings = StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(ndcX, ndcY)
            .setOverlayFrameAnchor(0f, 0f)
            .setRotationDegrees(-item.rotationDegrees)
            .setAlphaScale(item.opacity.coerceIn(0f, 1f))
            .build()

        val hiddenSettings = StaticOverlaySettings.Builder()
            .setAlphaScale(0f)
            .build()

        val startUs = (item.startTimeMs - timeOffsetMs) * 1000L
        val endUs = (item.endTimeMs - timeOffsetMs) * 1000L

        return object : BitmapOverlay() {
            override fun getBitmap(presentationTimeUs: Long): Bitmap {
                return if (presentationTimeUs in startUs..endUs) renderedBitmap else transparentPixel
            }

            override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                return if (presentationTimeUs in startUs..endUs) visibleSettings else hiddenSettings
            }
        }
    }

    private fun createStickerOverlay(item: StickerOverlayItem, timeOffsetMs: Long): BitmapOverlay {
        val renderedBitmap = renderStickerToBitmap(item)
        val ndcX = (item.xNorm * 2f - 1f).coerceIn(-1f, 1f)
        val ndcY = (1f - item.yNorm * 2f).coerceIn(-1f, 1f)
        val sc = item.scale.coerceIn(0.2f, 3.0f)

        val visibleSettings = StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(ndcX, ndcY)
            .setOverlayFrameAnchor(0f, 0f)
            .setScale(sc, sc)
            .setRotationDegrees(-item.rotationDegrees)
            .setAlphaScale(item.opacity.coerceIn(0f, 1f))
            .build()

        val hiddenSettings = StaticOverlaySettings.Builder()
            .setAlphaScale(0f)
            .build()

        val startUs = (item.startTimeMs - timeOffsetMs) * 1000L
        val endUs = (item.endTimeMs - timeOffsetMs) * 1000L

        return object : BitmapOverlay() {
            override fun getBitmap(presentationTimeUs: Long): Bitmap {
                return if (presentationTimeUs in startUs..endUs) renderedBitmap else transparentPixel
            }

            override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                return if (presentationTimeUs in startUs..endUs) visibleSettings else hiddenSettings
            }
        }
    }

    fun renderTextToBitmap(item: TextOverlayItem): Bitmap {
        val text = item.text.ifBlank { " " }
        val lines = text.split('\n')

        val baseFamily = when (item.fontStyle) {
            TextFontStyle.SANS -> Typeface.SANS_SERIF
            TextFontStyle.SERIF -> Typeface.SERIF
            TextFontStyle.MONOSPACE -> Typeface.MONOSPACE
        }
        val style = when {
            item.isBold && item.isItalic -> Typeface.BOLD_ITALIC
            item.isBold -> Typeface.BOLD
            item.isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val typeface = Typeface.create(baseFamily, style)

        val textSizePx = (item.fontSizeSp * 2.8f).coerceIn(28f, 220f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = textSizePx
            color = item.colorArgb
            textAlign = Paint.Align.CENTER
            setShadowLayer(6f, 0f, 3f, Color.argb(140, 0, 0, 0))
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = textSizePx
            color = item.strokeColorArgb
            textAlign = Paint.Align.CENTER
            this.style = Paint.Style.STROKE
            strokeWidth = (textSizePx * 0.08f).coerceAtLeast(3f)
            strokeJoin = Paint.Join.ROUND
        }

        val fm = textPaint.fontMetrics
        val lineHeight = (fm.descent - fm.ascent) * 1.15f
        val maxWidth = lines.maxOfOrNull { textPaint.measureText(it) } ?: 64f
        val padH = textSizePx * 0.6f
        val padV = textSizePx * 0.35f

        val bmpWidth = ceil(maxWidth + padH * 2f).toInt().coerceIn(32, 1800)
        val bmpHeight = ceil(lineHeight * lines.size + padV * 2f).toInt().coerceIn(32, 1200)

        val bmp = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        if (item.hasBackground && Color.alpha(item.backgroundColorArgb) > 0) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.backgroundColorArgb
                this.style = Paint.Style.FILL
            }
            val radius = textSizePx * 0.32f
            canvas.drawRoundRect(
                RectF(4f, 4f, bmpWidth - 4f, bmpHeight - 4f),
                radius,
                radius,
                bgPaint
            )
        }

        val cx = bmpWidth / 2f
        var y = padV - fm.ascent
        for (line in lines) {
            if (item.hasStroke) {
                canvas.drawText(line, cx, y, strokePaint)
            }
            canvas.drawText(line, cx, y, textPaint)
            y += lineHeight
        }
        return bmp
    }

    fun renderStickerToBitmap(item: StickerOverlayItem): Bitmap {
        val path = item.imagePath
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.exists()) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, opts)
                val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
                val sample = if (maxDim > 384) (maxDim / 384).coerceAtLeast(1) else 1
                val decoded = BitmapFactory.decodeFile(
                    path,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
                if (decoded != null) return decoded
            }
        }

        val emoji = item.emoji ?: item.label
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 132f
            textAlign = Paint.Align.CENTER
        }
        val fm = paint.fontMetrics
        val baseline = size / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(emoji, size / 2f, baseline, paint)
        return bmp
    }
}
