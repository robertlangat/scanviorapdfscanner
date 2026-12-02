package com.mobitechtechnologies.scanviora.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** A point in normalized (0..1) or pixel coordinates, depending on context. */
data class Pt(val x: Float, val y: Float)

/**
 * Four document corners in normalized image coordinates (0..1), ordered
 * top-left, top-right, bottom-right, bottom-left.
 */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    val points: List<Pt> get() = listOf(tl, tr, br, bl)

    fun serialize(): String = points.joinToString(";") { "${it.x},${it.y}" }

    fun scaled(w: Float, h: Float): Quad =
        Quad(Pt(tl.x * w, tl.y * h), Pt(tr.x * w, tr.y * h), Pt(br.x * w, br.y * h), Pt(bl.x * w, bl.y * h))

    /** Twice the signed area via the shoelace formula, absolute value halved. */
    fun area(): Float {
        val p = points
        var s = 0f
        for (i in p.indices) {
            val a = p[i]; val b = p[(i + 1) % p.size]
            s += a.x * b.y - b.x * a.y
        }
        return abs(s) / 2f
    }

    fun isConvex(): Boolean {
        val p = points
        var sign = 0
        for (i in p.indices) {
            val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (cross != 0f) {
                val s = if (cross > 0) 1 else -1
                if (sign == 0) sign = s else if (s != sign) return false
            }
        }
        return true
    }

    /** Output size (pixels) for perspective correction of this quad (already in pixel space). */
    fun outputSize(): Pair<Int, Int> {
        val top = dist(tl, tr); val bottom = dist(bl, br)
        val left = dist(tl, bl); val right = dist(tr, br)
        return Pair(max(top, bottom).toInt().coerceAtLeast(1), max(left, right).toInt().coerceAtLeast(1))
    }

    fun isFullFrame(): Boolean = this == FULL

    companion object {
        val FULL = Quad(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))

        fun parse(s: String?): Quad? {
            if (s.isNullOrBlank()) return null
            val pts = s.split(";").mapNotNull { part ->
                val xy = part.split(",")
                if (xy.size != 2) null else {
                    val x = xy[0].toFloatOrNull(); val y = xy[1].toFloatOrNull()
                    if (x == null || y == null) null else Pt(x, y)
                }
            }
            return if (pts.size == 4) Quad(pts[0], pts[1], pts[2], pts[3]) else null
        }

        /** Orders four arbitrary points into TL, TR, BR, BL. */
        fun fromUnordered(points: List<Pt>): Quad {
            require(points.size == 4) { "Need exactly 4 points" }
            val tl = points.minBy { it.x + it.y }
            val br = points.maxBy { it.x + it.y }
            val rest = points.filter { it !== tl && it !== br }.ifEmpty { points }
            val tr = rest.maxBy { it.x - it.y }
            val bl = rest.minBy { it.x - it.y }
            return Quad(tl, tr, br, bl)
        }

        private fun dist(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)
    }
}

/** Rotates a normalized quad by a multiple of 90 degrees clockwise (to follow page rotation). */
fun Quad.rotated90Cw(times: Int): Quad {
    var q = this
    repeat(((times % 4) + 4) % 4) {
        fun r(p: Pt) = Pt(1f - p.y, p.x)
        // after rotating CW the old bottom-left becomes the new top-left
        q = Quad(r(q.bl), r(q.tl), r(q.tr), r(q.br))
    }
    return q
}
