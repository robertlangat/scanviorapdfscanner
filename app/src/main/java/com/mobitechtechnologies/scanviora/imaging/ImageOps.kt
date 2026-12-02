package com.mobitechtechnologies.scanviora.imaging

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.mobitechtechnologies.scanviora.core.EdgeDetector
import com.mobitechtechnologies.scanviora.core.FilterPreset
import com.mobitechtechnologies.scanviora.core.Filters
import com.mobitechtechnologies.scanviora.core.Quad
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Bitmap helpers. All functions are blocking; call from Dispatchers.Default/IO. */
object ImageOps {
    const val ORIGINAL_MAX = 3000
    const val PROCESSED_MAX = 2000
    const val THUMB_MAX = 360

    class UnreadableImageException(msg: String) : Exception(msg)

    /** Decodes an image stream, applying EXIF rotation and downscaling so the long side <= [maxSide]. */
    fun decodeNormalized(resolver: ContentResolver, uri: Uri, maxSide: Int = ORIGINAL_MAX): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw UnreadableImageException("Cannot open file")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw UnreadableImageException("Not a supported image")
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, maxSide) }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw UnreadableImageException("Image is corrupt or unsupported")
        val orientation = resolver.openInputStream(uri)?.use { exifOrientation(it) } ?: ExifInterface.ORIENTATION_NORMAL
        return scaleDown(applyOrientation(decoded, orientation), maxSide)
    }

    fun decodeFileNormalized(file: File, maxSide: Int = ORIGINAL_MAX): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) throw UnreadableImageException("Image is corrupt or unsupported")
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, maxSide) }
        val decoded = BitmapFactory.decodeFile(file.path, opts) ?: throw UnreadableImageException("Image is corrupt")
        val orientation = file.inputStream().use { exifOrientation(it) }
        return scaleDown(applyOrientation(decoded, orientation), maxSide)
    }

    fun decodeFile(file: File, maxSide: Int = Int.MAX_VALUE): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = if (maxSide == Int.MAX_VALUE) 1 else sampleFor(bounds.outWidth, bounds.outHeight, maxSide)
        }
        return BitmapFactory.decodeFile(file.path, opts)
    }

    private fun exifOrientation(stream: InputStream): Int =
        runCatching { ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return src
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also { if (it !== src) src.recycle() }
    }

    fun sampleFor(w: Int, h: Int, maxSide: Int): Int {
        var s = 1
        while (max(w, h) / (s * 2) >= maxSide) s *= 2
        return s
    }

    fun scaleDown(src: Bitmap, maxSide: Int): Bitmap {
        val longSide = max(src.width, src.height)
        if (longSide <= maxSide) return src
        val f = maxSide.toFloat() / longSide
        return Bitmap.createScaledBitmap(src, (src.width * f).roundToInt().coerceAtLeast(1), (src.height * f).roundToInt().coerceAtLeast(1), true)
            .also { if (it !== src) src.recycle() }
    }

    fun saveJpeg(bmp: Bitmap, file: File, quality: Int = 92) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    /** Runs automatic edge detection on a small copy of [bmp]. */
    fun detectQuad(bmp: Bitmap): Quad? {
        val small = scaleDown(bmp.copy(Bitmap.Config.ARGB_8888, false), 360)
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val q = EdgeDetector.detect(EdgeDetector.toGray(px), small.width, small.height)
        small.recycle()
        return q
    }

    /** Perspective-corrects [src] to the normalized [quad] using a 4-point homography. */
    fun warp(src: Bitmap, quad: Quad): Bitmap {
        if (quad.isFullFrame()) return src
        val p = quad.scaled(src.width.toFloat(), src.height.toFloat())
        val (w, h) = p.outputSize()
        val scale = minOf(1f, PROCESSED_MAX.toFloat() / max(w, h))
        val ow = (w * scale).roundToInt().coerceAtLeast(1); val oh = (h * scale).roundToInt().coerceAtLeast(1)
        val m = Matrix()
        val ok = m.setPolyToPoly(
            floatArrayOf(p.tl.x, p.tl.y, p.tr.x, p.tr.y, p.br.x, p.br.y, p.bl.x, p.bl.y), 0,
            floatArrayOf(0f, 0f, ow.toFloat(), 0f, ow.toFloat(), oh.toFloat(), 0f, oh.toFloat()), 0, 4,
        )
        if (!ok) return src
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        return out
    }

    fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return src
        val m = Matrix().apply { postRotate(d.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    fun applyFilter(src: Bitmap, preset: FilterPreset, brightness: Float, contrast: Float): Bitmap {
        if (preset == FilterPreset.ORIGINAL && brightness == 0f && contrast == 1f) return src
        val bmp = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val out = Filters.apply(px, w, h, preset, brightness, contrast)
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Full non-destructive pipeline: original -> crop/warp -> rotate -> filter. */
    fun render(original: Bitmap, quad: Quad, rotation: Int, preset: FilterPreset, brightness: Float, contrast: Float): Bitmap {
        val warped = scaleDown(warp(original, quad).let { if (it === original) original.copy(Bitmap.Config.ARGB_8888, false) else it }, PROCESSED_MAX)
        val rotated = rotate(warped, rotation)
        if (rotated !== warped) warped.recycle()
        val filtered = applyFilter(rotated, preset, brightness, contrast)
        if (filtered !== rotated) rotated.recycle()
        return filtered
    }
}
