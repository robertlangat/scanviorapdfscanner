package com.mobitechtechnologies.scanviora.core

/** Builds a safe SQLite FTS4 MATCH expression from free-form user input. */
object SearchQuery {
    fun toFtsMatch(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val parts = mutableListOf<String>()
        // quoted phrases stay phrases
        val phrase = Regex("\"([^\"]+)\"")
        var rest = trimmed
        phrase.findAll(trimmed).forEach { m ->
            val words = tokens(m.groupValues[1])
            if (words.isNotEmpty()) parts += "\"" + words.joinToString(" ") + "\""
        }
        rest = phrase.replace(rest, " ")
        val words = tokens(rest)
        // Multi-word input without quotes is treated as a phrase-ish AND search;
        // the last word gets a prefix wildcard for type-ahead.
        words.forEachIndexed { i, w -> parts += if (i == words.lastIndex) "$w*" else w }
        return parts.joinToString(" ").ifBlank { null }
    }

    private fun tokens(s: String): List<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
}

/** Parses page-selection strings such as "1-3, 5" into zero-based indices. */
object PageSelection {
    fun parse(spec: String, pageCount: Int): List<Int>? {
        if (spec.isBlank()) return (0 until pageCount).toList()
        val out = linkedSetOf<Int>()
        for (raw in spec.split(',')) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            val range = part.split('-').map { it.trim() }
            when (range.size) {
                1 -> { val n = range[0].toIntOrNull() ?: return null; if (n !in 1..pageCount) return null; out += n - 1 }
                2 -> {
                    val a = range[0].toIntOrNull() ?: return null; val b = range[1].toIntOrNull() ?: return null
                    if (a !in 1..pageCount || b !in 1..pageCount || a > b) return null
                    for (n in a..b) out += n - 1
                }
                else -> return null
            }
        }
        return out.toList().ifEmpty { null }
    }
}

object FileNames {
    private val illegal = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    fun sanitize(name: String, fallback: String = "Scanviora"): String {
        val cleaned = illegal.replace(name, "_").trim().trim('.').take(80)
        return cleaned.ifBlank { fallback }
    }
}

/** A recognized line with normalized (0..1) bounding box relative to the processed page image. */
data class OcrLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Generic undo/redo history for immutable editor states. */
class EditHistory<T>(initial: T, private val limit: Int = 100) {
    private val undo = ArrayDeque<T>()
    private val redo = ArrayDeque<T>()
    var current: T = initial
        private set

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun push(next: T) {
        if (next == current) return
        undo.addLast(current)
        if (undo.size > limit) undo.removeFirst()
        current = next
        redo.clear()
    }

    fun undo(): T { if (canUndo) { redo.addLast(current); current = undo.removeLast() }; return current }
    fun redo(): T { if (canRedo) { undo.addLast(current); current = redo.removeLast() }; return current }
    fun reset(state: T) { undo.clear(); redo.clear(); current = state }
}
