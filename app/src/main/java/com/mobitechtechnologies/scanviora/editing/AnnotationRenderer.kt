package com.mobitechtechnologies.scanviora.editing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.mobitechtechnologies.scanviora.core.Annotation
import com.mobitechtechnologies.scanviora.core.PageEdits
import com.mobitechtechnologies.scanviora.core.Watermark

/** Flattens annotations and watermark onto a copy of a page bitmap (used for export and print). */
object AnnotationRenderer {

    fun flatten(src: Bitmap, edits: PageEdits, watermark: Watermark?): Bitmap {
        if (edits.isEmpty() && watermark == null) return src
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        draw(Canvas(out), out.width.toFloat(), out.height.toFloat(), edits, watermark)
        return out
    }

    fun draw(canvas: Canvas, w: Float, h: Float, edits: PageEdits, watermark: Watermark?) {
        for (a in edits.annotations) when (a) {
            is Annotation.Highlight -> canvas.drawRect(
                RectF(a.left * w, a.top * h, a.right * w, a.bottom * h),
                Paint().apply { color = a.color.toInt(); style = Paint.Style.FILL },
            )
            is Annotation.Ink -> if (a.points.size > 1) {
                val path = Path().apply {
                    moveTo(a.points[0].x * w, a.points[0].y * h)
                    for (p in a.points.drop(1)) lineTo(p.x * w, p.y * h)
                }
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = a.color.toInt(); style = Paint.Style.STROKE; strokeWidth = a.strokeWidth * w
                    strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                })
            }
            is Annotation.Note -> {
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = a.color.toInt(); textSize = a.textSize * w }
                val lines = a.text.split('\n')
                val lineH = tp.fontSpacing
                val width = lines.maxOf { tp.measureText(it) }
                val x = a.x * w; val y = a.y * h
                val pad = tp.textSize * 0.4f
                canvas.drawRoundRect(
                    RectF(x - pad, y - pad, x + width + pad, y + lineH * lines.size + pad), pad, pad,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2FFF4CC.toInt() },
                )
                lines.forEachIndexed { i, line -> canvas.drawText(line, x, y + lineH * (i + 1) - tp.descent(), tp) }
            }
        }
        if (watermark != null && watermark.text.isNotBlank()) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = watermark.color.toInt(); alpha = (watermark.opacity.coerceIn(0.05f, 1f) * 255).toInt()
                textSize = minOf(w, h) / 9f; isFakeBoldText = true; textAlign = Paint.Align.CENTER
            }
            canvas.save()
            canvas.translate(w / 2, h / 2)
            if (watermark.diagonal) canvas.rotate(-35f)
            canvas.drawText(watermark.text, 0f, -(p.ascent() + p.descent()) / 2, p)
            canvas.restore()
        }
    }
}
