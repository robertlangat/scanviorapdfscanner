package com.mobitechtechnologies.scanviora.editing

import com.mobitechtechnologies.scanviora.core.Annotation
import com.mobitechtechnologies.scanviora.core.PageEdits
import com.mobitechtechnologies.scanviora.core.Pt
import org.json.JSONArray
import org.json.JSONObject

object AnnotationCodec {
    fun encode(edits: PageEdits): String? {
        if (edits.isEmpty()) return null
        val arr = JSONArray()
        for (a in edits.annotations) {
            val o = JSONObject().put("c", a.color)
            when (a) {
                is Annotation.Highlight -> o.put("k", "h").put("l", a.left.toDouble()).put("t", a.top.toDouble()).put("r", a.right.toDouble()).put("b", a.bottom.toDouble())
                is Annotation.Ink -> {
                    o.put("k", "i").put("w", a.strokeWidth.toDouble())
                    val pts = JSONArray(); a.points.forEach { pts.put(it.x.toDouble()); pts.put(it.y.toDouble()) }
                    o.put("p", pts)
                }
                is Annotation.Note -> o.put("k", "n").put("x", a.x.toDouble()).put("y", a.y.toDouble()).put("s", a.text).put("z", a.textSize.toDouble())
            }
            arr.put(o)
        }
        return arr.toString()
    }

    fun decode(json: String?): PageEdits {
        if (json.isNullOrBlank()) return PageEdits()
        return runCatching {
            val arr = JSONArray(json)
            PageEdits((0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i); val c = o.getLong("c")
                fun f(k: String) = o.getDouble(k).toFloat()
                when (o.getString("k")) {
                    "h" -> Annotation.Highlight(f("l"), f("t"), f("r"), f("b"), c)
                    "i" -> {
                        val p = o.getJSONArray("p")
                        Annotation.Ink((0 until p.length() / 2).map { j -> Pt(p.getDouble(2 * j).toFloat(), p.getDouble(2 * j + 1).toFloat()) }, f("w"), c)
                    }
                    "n" -> Annotation.Note(f("x"), f("y"), o.getString("s"), f("z"), c)
                    else -> null
                }
            })
        }.getOrDefault(PageEdits())
    }
}
