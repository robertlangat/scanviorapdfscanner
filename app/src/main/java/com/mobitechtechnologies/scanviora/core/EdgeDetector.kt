package com.mobitechtechnologies.scanviora.core

import kotlin.math.max
import kotlin.math.min

/**
 * Classical, dependency-free document boundary detection.
 *
 * Works on a small grayscale copy of the frame (callers downscale to ~360px).
 * Steps: box blur -> Otsu threshold -> largest connected bright region
 * (paper is almost always lighter than the surface it lies on) -> corner
 * extremes along both diagonals -> sanity checks. Returns null when it is not
 * confident, so the UI falls back to manual corners.
 */
object EdgeDetector {

    fun detect(gray: IntArray, width: Int, height: Int): Quad? {
        if (width < 16 || height < 16 || gray.size != width * height) return null
        val blurred = boxBlur(gray, width, height, 2)
        val t = otsu(blurred)
        val mask = BooleanArray(blurred.size) { blurred[it] > t }
        val (component, count) = largestComponent(mask, width, height) ?: return null
        val frac = count.toFloat() / (width * height)
        if (frac < 0.12f || frac > 0.985f) return null

        var tl = -1; var tr = -1; var br = -1; var bl = -1
        var sMin = Int.MAX_VALUE; var sMax = Int.MIN_VALUE
        var dMin = Int.MAX_VALUE; var dMax = Int.MIN_VALUE
        for (i in component.indices) {
            if (!component[i]) continue
            val x = i % width; val y = i / width
            val s = x + y; val d = x - y
            if (s < sMin) { sMin = s; tl = i }
            if (s > sMax) { sMax = s; br = i }
            if (d > dMax) { dMax = d; tr = i }
            if (d < dMin) { dMin = d; bl = i }
        }
        fun pt(i: Int) = Pt((i % width + 0.5f) / width, (i / width + 0.5f) / height)
        val quad = Quad(pt(tl), pt(tr), pt(br), pt(bl))
        if (!quad.isConvex()) return null
        if (quad.area() < 0.10f) return null
        // Region must roughly fill its quad; otherwise it is a blob, not a sheet.
        if (count.toFloat() / (width * height) < quad.area() * 0.70f) return null
        return quad
    }

    /** Converts ARGB pixels to 0..255 luma. */
    fun toGray(argb: IntArray): IntArray = IntArray(argb.size) {
        val c = argb[it]
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        (r * 299 + g * 587 + b * 114) / 1000
    }

    internal fun boxBlur(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val tmp = IntArray(src.size)
        val out = IntArray(src.size)
        for (y in 0 until h) {
            var sum = 0; var n = 0
            for (x in -radius..radius) { val xx = x.coerceIn(0, w - 1); sum += src[y * w + xx]; n++ }
            for (x in 0 until w) {
                tmp[y * w + x] = sum / n
                val outX = (x - radius).coerceIn(0, w - 1); val inX = (x + radius + 1).coerceIn(0, w - 1)
                sum += src[y * w + inX] - src[y * w + outX]
            }
        }
        for (x in 0 until w) {
            var sum = 0; var n = 0
            for (y in -radius..radius) { val yy = y.coerceIn(0, h - 1); sum += tmp[yy * w + x]; n++ }
            for (y in 0 until h) {
                out[y * w + x] = sum / n
                val outY = (y - radius).coerceIn(0, h - 1); val inY = (y + radius + 1).coerceIn(0, h - 1)
                sum += tmp[inY * w + x] - tmp[outY * w + x]
            }
        }
        return out
    }

    internal fun otsu(gray: IntArray): Int {
        val hist = IntArray(256)
        for (v in gray) hist[v.coerceIn(0, 255)]++
        val total = gray.size
        var sum = 0.0
        for (i in 0..255) sum += i.toDouble() * hist[i]
        var sumB = 0.0; var wB = 0; var best = 0.0; var threshold = 127
        for (i in 0..255) {
            wB += hist[i]; if (wB == 0) continue
            val wF = total - wB; if (wF == 0) break
            sumB += i.toDouble() * hist[i]
            val mB = sumB / wB; val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; threshold = i }
        }
        return threshold
    }

    /** Returns the mask of the largest 4-connected true region and its size. */
    internal fun largestComponent(mask: BooleanArray, w: Int, h: Int): Pair<BooleanArray, Int>? {
        val labels = IntArray(mask.size)
        val stack = IntArray(mask.size)
        var label = 0; var bestLabel = 0; var bestSize = 0
        for (start in mask.indices) {
            if (!mask[start] || labels[start] != 0) continue
            label++
            var sp = 0; stack[sp++] = start; labels[start] = label
            var size = 0
            while (sp > 0) {
                val i = stack[--sp]; size++
                val x = i % w; val y = i / w
                if (x > 0) { val j = i - 1; if (mask[j] && labels[j] == 0) { labels[j] = label; stack[sp++] = j } }
                if (x < w - 1) { val j = i + 1; if (mask[j] && labels[j] == 0) { labels[j] = label; stack[sp++] = j } }
                if (y > 0) { val j = i - w; if (mask[j] && labels[j] == 0) { labels[j] = label; stack[sp++] = j } }
                if (y < h - 1) { val j = i + w; if (mask[j] && labels[j] == 0) { labels[j] = label; stack[sp++] = j } }
            }
            if (size > bestSize) { bestSize = size; bestLabel = label }
        }
        if (bestLabel == 0) return null
        return Pair(BooleanArray(mask.size) { labels[it] == bestLabel }, bestSize)
    }

    /** Picks a downscale factor so the longest side is about [target] pixels. */
    fun sampleSize(w: Int, h: Int, target: Int = 360): Int = max(1, max(w, h) / max(1, min(target, max(w, h))))
}
