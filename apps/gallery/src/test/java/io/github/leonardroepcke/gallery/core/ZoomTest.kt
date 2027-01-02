package io.github.leonardroepcke.gallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTest {
    private val fitted = fit(4000f, 3000f, 1000f, 2000f)

    @Test
    fun `a picture is centred and never leaves the screen`() {
        assertEquals(Box(0f, 625f, 1000f, 750f), fitted)
        assertEquals(fitted, zoomed(fitted, Zoom(), 1000f, 2000f))
        assertEquals(Zoom(2f, 500f, 0f), Zoom(2f, 9000f, 300f).kept(fitted, 1000f, 2000f))
    }

    @Test
    fun `the point under the finger stays there`() {
        val before = zoomed(fitted, Zoom(), 1000f, 2000f)
        val after = zoomed(fitted, Zoom().around(700f, 900f, 3f, 1000f, 2000f), 1000f, 2000f)
        assertEquals((700f - before.left) / before.width, (700f - after.left) / after.width, 0.001f)
        assertEquals((900f - before.top) / before.height, (900f - after.top) / after.height, 0.001f)
    }

    @Test
    fun `tiles cover the visible part in a fitting resolution`() {
        val whole = tilesFor(4000, 3000, fitted, 1000f, 2000f)
        assertEquals(4, whole[0].sample)
        assertEquals(4, whole.size)
        val close = tilesFor(4000, 3000, Box(-1500f, -500f, 4000f, 3000f), 1000f, 2000f)
        assertEquals(1, close[0].sample)
        assertEquals(setOf(2, 3, 4), close.map { it.column }.toSet())
        assertEquals(setOf(0, 1, 2, 3, 4), close.map { it.row }.toSet())
        assertEquals(Region(3584, 2560, 4000, 3000), Tile(1, 7, 5).region(4000, 3000))
    }

    @Test
    fun `turned pictures read the matching stored part`() {
        val part = Region(0, 0, 100, 50)
        assertEquals(Region(0, 200, 50, 300), part.stored(90, 300, 400))
        assertEquals(Region(200, 350, 300, 400), part.stored(180, 300, 400))
        assertEquals(Region(350, 0, 400, 100), part.stored(270, 300, 400))
    }

    @Test
    fun `the opening picture starts exactly on its cell`() {
        val cell = Box(10f, 20f, 200f, 200f)
        val full = cover(cell, 1000f, 750f)
        val square = centreSquare(full)
        assertEquals(cell.left, square.left, 0.01f)
        assertEquals(cell.top, square.top, 0.01f)
        assertEquals(cell.width, square.width, 0.01f)
        assertEquals(full, between(full, fitted, 0f))
        assertEquals(fitted, between(full, fitted, 1f))
    }

    @Test
    fun `swiping changes the picture unless there is more of it to see`() {
        val decide = { zoom: Zoom, travel: Travel -> nextMode(Mode.UNDECIDED, travel, zoom, fitted, 1000f, 20f) }
        assertEquals(Mode.SWIPE, decide(Zoom(), Travel(1, -100f, 30f)))
        assertEquals(Mode.PULL, decide(Zoom(), Travel(1, 10f, 100f)))
        assertEquals(Mode.UNDECIDED, decide(Zoom(), Travel(1, 5f, 5f)))
        assertEquals(Mode.ZOOM, decide(Zoom(2f), Travel(1, -100f, 0f)))
        assertEquals(Mode.SWIPE, decide(Zoom(2f, -500f), Travel(1, -100f, 0f)))
        assertEquals(Mode.ZOOM, decide(Zoom(), Travel(2, 0f, 0f)))
        assertEquals(Mode.SWIPE, nextMode(Mode.SWIPE, Travel(2, 0f, 0f), Zoom(), fitted, 1000f, 20f))
    }

    @Test
    fun `small helpers`() {
        assertEquals(PlaceOnMap(47.6603, 9.1758), placeFromText("+47.6603+009.1758/"))
        assertNull(placeFromText("nowhere"))
        assertEquals("1:05", durationText(65_400))
        assertEquals("1:00:01", durationText(3_601_000))
        assertTrue(kindsWanted(listOf("image/*"))(picture(1)))
        assertTrue(!kindsWanted(listOf("video/*"))(picture(1)))
        assertTrue(kindsWanted(listOf("vnd.android.cursor.dir/image"))(picture(1)))
    }
}
