package com.mobitechtechnologies.scanviora.core

import kotlin.math.roundToInt

enum class FilterPreset(val label: String) {
    ORIGINAL("Original"),
    ENHANCED_COLOR("Enhanced Color"),
    GRAYSCALE("Grayscale"),
    BLACK_WHITE("Black & White");

    companion object {
        fun fromName(name: String?): FilterPreset = entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}

/**
 * Pixel-level enhancement on ARGB int arrays. Always applied to a copy of the
 * preserved original so users can change their mind later.
 *
 * @param brightness -1..1 (0 = unchanged)
 * @param contrast   0.5..2 (1 = unchanged)
 */
object Filters {

    fun apply(src: IntArray, width: Int, height: Int, preset: FilterPreset, brightness: Float, contrast: Float): IntArray {
        val px = src.copyOf()
        when (preset) {
            FilterPreset.ORIGINAL -> Unit
            FilterPreset.ENHANCED_COLOR -> enhanceColor(px)
            FilterPreset.GRAYSCALE -> grayscale(px)
            FilterPreset.BLACK_WHITE -> blackWhite(px, width, height)
        }
        if (brightness != 0f || contrast != 1f) brightnessContrast(px, brightness, contrast)
        return px
    }

    private fun channel(c: Int, shift: Int) = (c shr shift) and 0xFF
    private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v
    private fun pack(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)

    /** Per-channel levels stretch (1%..99% percentiles) plus a mild saturation boost. */
    internal fun enhanceColor(px: IntArray) {
        val lo = IntArray(3); val hi = IntArray(3)
        for (ch in 0..2) {
            val shift = 16 - ch * 8
            val hist = IntArray(256)
            for (c in px) hist[channel(c, shift)]++
            lo[ch] = percentile(hist, px.size, 0.01); hi[ch] = percentile(hist, px.size, 0.99)
            if (hi[ch] - lo[ch] < 32) { lo[ch] = 0; hi[ch] = 255 }
        }
        for (i in px.indices) {
            val c = px[i]; val a = channel(c, 24)
            var r = (channel(c, 16) - lo[0]) * 255 / (hi[0] - lo[0])
            var g = (channel(c, 8) - lo[1]) * 255 / (hi[1] - lo[1])
            var b = (channel(c, 0) - lo[2]) * 255 / (hi[2] - lo[2])
            val l = (r * 299 + g * 587 + b * 114) / 1000
            r = l + ((r - l) * 1.25f).roundToInt(); g = l + ((g - l) * 1.25f).roundToInt(); b = l + ((b - l) * 1.25f).roundToInt()
            px[i] = pack(a, r, g, b)
        }
    }

    private fun percentile(hist: IntArray, total: Int, p: Double): Int {
        val target = (total * p).toInt(); var acc = 0
        for (i in 0..255) { acc += hist[i]; if (acc > target) return i }
        return 255
    }

    internal fun grayscale(px: IntArray) {
        for (i in px.indices) {
            val c = px[i]
            val l = (channel(c, 16) * 299 + channel(c, 8) * 587 + channel(c, 0) * 114) / 1000
            px[i] = pack(channel(c, 24), l, l, l)
        }
    }

    /** Bradley adaptive threshold: robust to shadows and uneven lighting. */
    internal fun blackWhite(px: IntArray, w: Int, h: Int) {
        val gray = EdgeDetector.toGray(px)
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) {
                row += gray[y * w + x]
                integral[(y + 1) * (w + 1) + (x + 1)] = integral[y * (w + 1) + (x + 1)] + row
            }
        }
        val s = maxOf(8, w / 16); val half = s / 2
        for (y in 0 until h) for (x in 0 until w) {
            val x1 = maxOf(0, x - half); val x2 = minOf(w - 1, x + half)
            val y1 = maxOf(0, y - half); val y2 = minOf(h - 1, y + half)
            val count = (x2 - x1 + 1) * (y2 - y1 + 1)
            val sum = integral[(y2 + 1) * (w + 1) + (x2 + 1)] - integral[y1 * (w + 1) + (x2 + 1)] -
                integral[(y2 + 1) * (w + 1) + x1] + integral[y1 * (w + 1) + x1]
            val v = if (gray[y * w + x].toLong() * count * 100 <= sum * 88) 0 else 255
            px[y * w + x] = pack(0xFF, v, v, v)
        }
    }

    internal fun brightnessContrast(px: IntArray, brightness: Float, contrast: Float) {
        val lut = IntArray(256) { v -> clamp((((v - 128) * contrast) + 128 + brightness * 128).roundToInt()) }
        for (i in px.indices) {
            val c = px[i]
            px[i] = pack(channel(c, 24), lut[channel(c, 16)], lut[channel(c, 8)], lut[channel(c, 0)])
        }
    }
}
