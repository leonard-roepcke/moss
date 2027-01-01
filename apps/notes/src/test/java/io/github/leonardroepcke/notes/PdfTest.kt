package io.github.leonardroepcke.notes

import io.github.leonardroepcke.notes.core.pdf.Camera
import io.github.leonardroepcke.notes.core.pdf.Frame
import io.github.leonardroepcke.notes.core.pdf.PageLayout
import io.github.leonardroepcke.notes.core.pdf.PdfEdits
import io.github.leonardroepcke.notes.core.pdf.PdfPage
import io.github.leonardroepcke.notes.core.pdf.Pen
import io.github.leonardroepcke.notes.core.pdf.Point
import io.github.leonardroepcke.notes.core.pdf.Remark
import io.github.leonardroepcke.notes.core.pdf.Stroke
import io.github.leonardroepcke.notes.core.pdf.remarkBox
import io.github.leonardroepcke.notes.core.pdf.thinned
import io.github.leonardroepcke.notes.core.pdf.touches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTest {
    private val frame = Frame(10f, 20f, 200f, 400f, 0)
    private val stroke = Stroke("a", 0, listOf(Point(0f, 0f), Point(100f, 0f)), 0, 2f, Pen.INK)

    @Test
    fun `page and view points match for every rotation`() {
        assertEquals(Point(0f, 0f), frame.toView(Point(10f, 420f)))
        assertEquals(Point(1f, 0f), frame.turned(90).toView(Point(10f, 420f)))
        listOf(0, 90, 180, 270).map(frame::turned).forEach { turned ->
            val back = turned.toPage(turned.toView(Point(60f, 90f)))
            assertEquals(60f, back.across, 0.01f)
            assertEquals(90f, back.up, 0.01f)
        }
    }

    @Test
    fun `a remark reads to the right and down in every rotation`() = listOf(0, 90, 180, 270).forEach { rotation ->
        val turned = frame.turned(rotation)
        val remark = Remark("r", 0, turned.toPage(Point(0.2f, 0.3f)), "ab", 0)
        val box = remarkBox(remark, rotation, 30f)
        val corners = listOf(Point(box.left, box.bottom), Point(box.right, box.top)).map(turned::toView)
        assertEquals(0.2f, corners.minOf { it.across }, 0.001f)
        assertEquals(0.3f, corners.minOf { it.up }, 0.001f)
        assertEquals(30f / turned.shownWidth, corners.maxOf { it.across } - 0.2f, 0.001f)
    }

    @Test
    fun `the eraser hits only near strokes`() {
        assertTrue(touches(stroke, Point(50f, 3f), 3f))
        assertFalse(touches(stroke, Point(50f, 8f), 3f))
    }

    @Test
    fun `thinning keeps corners`() {
        val line = (0..50).map { Point(it.toFloat(), 0f) } + (1..50).map { Point(50f, it.toFloat()) }
        assertEquals(listOf(Point(0f, 0f), Point(50f, 0f), Point(50f, 50f)), thinned(line, 0.1f))
    }

    @Test
    fun `visible pages are found`() {
        val layout = PageLayout.of(List(100) { 1.5f }, 220f, 10f)
        assertEquals(0..0, layout.visible(0f, 200f))
        assertEquals(0..1, layout.visible(0f, 400f))
        assertEquals(1..1, layout.visible(330f, 500f))
        assertEquals(99..99, layout.visible(layout.height - 50, layout.height))
    }

    @Test
    fun `zooming keeps the focus in place`() {
        val zoomed = Camera(0f, 100f, 1f).zoomed(2f, 50f, 60f)
        assertEquals((100f + 60f) * 2, zoomed.top + 60f, 0.01f)
        assertEquals(Camera(), Camera(-5f, -9f, 1f).clamped(PageLayout.of(listOf(1f), 100f, 0f), 100f, 100f))
    }

    @Test
    fun `the last page cannot be deleted`() {
        val edits = PdfEdits(listOf(PdfPage(0), PdfPage(1)), listOf(stroke)).withoutPage(0)
        assertEquals(listOf(PdfPage(1)), edits.pages)
        assertTrue(edits.marks.isEmpty())
        assertEquals(edits, edits.withoutPage(1))
        assertEquals(90, edits.turned(1).pages.single().turn)
    }
}
