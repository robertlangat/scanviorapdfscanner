package com.mobitechtechnologies.scanviora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.math.abs

class EdgeDetectorTest {
    private fun synthetic(w: Int, h: Int, quad: Quad, paper: Int = 235, table: Int = 60): IntArray {
        val px = quad.scaled(w.toFloat(), h.toFloat())
        val out = IntArray(w * h) { table }
        for (y in 0 until h) for (x in 0 until w) {
            if (inside(px, x + 0.5f, y + 0.5f)) out[y * w + x] = paper
        }
        return out
    }

    private fun inside(q: Quad, x: Float, y: Float): Boolean {
        val p = q.points
        var sign = 0
        for (i in 0 until 4) {
            val a = p[i]; val b = p[(i + 1) % 4]
            val c = (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)
            val s = if (c >= 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    @Test fun detectsSkewedSheet() {
        val truth = Quad(Pt(0.18f, 0.12f), Pt(0.80f, 0.17f), Pt(0.86f, 0.90f), Pt(0.12f, 0.84f))
        val q = EdgeDetector.detect(synthetic(300, 400, truth), 300, 400)
        assertNotNull(q)
        truth.points.zip(q!!.points).forEach { (t, d) ->
            assertTrue("corner off: $t vs $d", abs(t.x - d.x) < 0.03f && abs(t.y - d.y) < 0.03f)
        }
    }

    @Test fun returnsNullForBlankFrame() {
        assertNull(EdgeDetector.detect(IntArray(200 * 200) { 128 }, 200, 200))
    }

    @Test fun returnsNullForTinyBlob() {
        val truth = Quad(Pt(0.45f, 0.45f), Pt(0.55f, 0.45f), Pt(0.55f, 0.55f), Pt(0.45f, 0.55f))
        assertNull(EdgeDetector.detect(synthetic(200, 200, truth), 200, 200))
    }
}

class GeometryTest {
    @Test fun ordersCorners() {
        val q = Quad.fromUnordered(listOf(Pt(0.9f, 0.9f), Pt(0.1f, 0.1f), Pt(0.1f, 0.9f), Pt(0.9f, 0.1f)))
        assertEquals(Pt(0.1f, 0.1f), q.tl); assertEquals(Pt(0.9f, 0.1f), q.tr)
        assertEquals(Pt(0.9f, 0.9f), q.br); assertEquals(Pt(0.1f, 0.9f), q.bl)
    }

    @Test fun serializeRoundTrip() {
        val q = Quad(Pt(0.1f, 0.2f), Pt(0.9f, 0.1f), Pt(0.95f, 0.9f), Pt(0.05f, 0.85f))
        assertEquals(q, Quad.parse(q.serialize()))
        assertNull(Quad.parse("garbage"))
    }

    @Test fun rotationFourTimesIsIdentity() {
        val q = Quad(Pt(0.1f, 0.2f), Pt(0.9f, 0.1f), Pt(0.95f, 0.9f), Pt(0.05f, 0.85f))
        val r = q.rotated90Cw(4)
        q.points.zip(r.points).forEach { (a, b) -> assertTrue(abs(a.x - b.x) < 1e-5 && abs(a.y - b.y) < 1e-5) }
        assertEquals(Quad.FULL, Quad.FULL.rotated90Cw(1))
    }

    @Test fun convexity() {
        assertTrue(Quad.FULL.isConvex())
        assertFalse(Quad(Pt(0f, 0f), Pt(1f, 1f), Pt(1f, 0f), Pt(0f, 1f)).isConvex())
    }
}

class FiltersTest {
    @Test fun grayscaleEqualizesChannels() {
        val out = Filters.apply(intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()), 2, 1, FilterPreset.GRAYSCALE, 0f, 1f)
        for (c in out) { val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255; assertTrue(r == g && g == b) }
    }

    @Test fun blackWhiteIsBinaryAndKeepsDarkText() {
        val w = 64; val h = 64
        val src = IntArray(w * h) { i -> val x = i % w; val y = i / w; if (y in 30..33 && x in 10..50) 0xFF202020.toInt() else 0xFFD0D0D0.toInt() }
        val out = Filters.apply(src, w, h, FilterPreset.BLACK_WHITE, 0f, 1f)
        assertTrue(out.all { (it and 0xFFFFFF) == 0 || (it and 0xFFFFFF) == 0xFFFFFF })
        assertEquals(0, out[31 * w + 30] and 0xFFFFFF)
        assertEquals(0xFFFFFF, out[5 * w + 5] and 0xFFFFFF)
    }

    @Test fun originalLeavesSourceUntouched() {
        val src = intArrayOf(0xFF123456.toInt())
        val out = Filters.apply(src, 1, 1, FilterPreset.ORIGINAL, 0.5f, 1f)
        assertEquals(0xFF123456.toInt(), src[0])
        assertTrue(((out[0] shr 16) and 255) > 0x12)
    }
}

class DocxWriterTest {
    @Test fun writesValidPackageInPageOrder() {
        val bytes = DocxWriter.toBytes("T & C", listOf(
            DocxWriter.Page("Page 1", listOf("alpha <one>")),
            DocxWriter.Page("Page 2", listOf("beta")),
            DocxWriter.Page("Page 3", listOf("gamma\u0001")),
        ))
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; entries[e.name] = z.readBytes().toString(Charsets.UTF_8) }
        }
        assertTrue(entries.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/styles.xml")))
        val doc = entries.getValue("word/document.xml")
        assertTrue(doc.indexOf("alpha") < doc.indexOf("beta") && doc.indexOf("beta") < doc.indexOf("gamma"))
        assertTrue(doc.contains("alpha &lt;one&gt;"))
        assertFalse(doc.contains("\u0001"))
        assertEquals(2, Regex("w:type=\"page\"").findAll(doc).count())
        assertTrue(entries.getValue("docProps/core.xml").contains("T &amp; C"))
    }

    @Test fun paragraphSplitting() {
        assertEquals(listOf("a\nb", "c"), DocxWriter.paragraphsOf("a\nb\n\n\nc\n"))
    }
}

class TextUtilsTest {
    @Test fun ftsQuery() {
        assertEquals("invoice total*", SearchQuery.toFtsMatch("Invoice  TOTAL"))
        assertEquals("\"net 30 days\" acme*", SearchQuery.toFtsMatch("\"Net 30 days\" acme"))
        assertEquals("drop table*", SearchQuery.toFtsMatch("drop'; table--"))
        assertNull(SearchQuery.toFtsMatch("   "))
        assertNull(SearchQuery.toFtsMatch("***"))
    }

    @Test fun pageSelection() {
        assertEquals(listOf(0, 1, 2, 4), PageSelection.parse("1-3, 5", 5))
        assertEquals(listOf(0, 1, 2), PageSelection.parse("", 3))
        assertNull(PageSelection.parse("0", 3)); assertNull(PageSelection.parse("2-9", 3)); assertNull(PageSelection.parse("x", 3))
    }

    @Test fun fileNames() {
        assertEquals("a_b_c", FileNames.sanitize("a/b:c"))
        assertEquals("Scanviora", FileNames.sanitize(" ... "))
    }

    @Test fun undoRedo() {
        val h = EditHistory(0)
        h.push(1); h.push(2)
        assertEquals(1, h.undo()); assertEquals(0, h.undo()); assertEquals(0, h.undo())
        assertEquals(1, h.redo()); h.push(5)
        assertFalse(h.canRedo); assertEquals(5, h.current)
    }
}
