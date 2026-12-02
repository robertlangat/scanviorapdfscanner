package com.mobitechtechnologies.scanviora.core

/**
 * Non-destructive page edits, stored separately from the original scan and
 * flattened only into exported files. Coordinates are normalized to the page.
 */
sealed interface Annotation {
    val color: Long

    data class Highlight(val left: Float, val top: Float, val right: Float, val bottom: Float, override val color: Long = 0x66F4E04DL) : Annotation
    data class Ink(val points: List<Pt>, val strokeWidth: Float = 0.006f, override val color: Long = 0xFFE2604BL) : Annotation
    data class Note(val x: Float, val y: Float, val text: String, val textSize: Float = 0.028f, override val color: Long = 0xFF1A1A1AL) : Annotation
}

data class Watermark(val text: String, val opacity: Float = 0.18f, val color: Long = 0xFF0F6E73L, val diagonal: Boolean = true)

data class PageEdits(val annotations: List<Annotation> = emptyList()) {
    fun plus(a: Annotation) = copy(annotations = annotations + a)
    fun isEmpty() = annotations.isEmpty()
}
