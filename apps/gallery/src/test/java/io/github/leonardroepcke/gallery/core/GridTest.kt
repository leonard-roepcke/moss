package io.github.leonardroepcke.gallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

val utc: ZoneId = ZoneId.of("UTC")

fun picture(id: Long, day: String = "2025-06-01", name: String = "IMG_$id.jpg", seconds: Long = 0, mime: String = "image/jpeg"): Media {
    val taken = (LocalDate.parse(day).toEpochDay() * 86_400 + seconds) * 1000
    return Media(id, name, "Camera", mime, taken, taken / 1000, 1000 + id, 4000, 3000, 0, 0)
}

class GridTest {
    private val grid = GridGeometry(intArrayOf(5, 1, 7), 3, 300f, 0f, 40f, before = 50f, after = 10f)

    @Test
    fun `cells sit in rows below their header`() {
        assertEquals(100f, grid.cell, 0f)
        assertEquals(90f, grid.top(0), 0f)
        assertEquals(190f, grid.top(3), 0f)
        assertEquals(100f, grid.left(4), 0f)
        assertEquals(290f + 40f, grid.top(5), 0f)
        assertEquals(50f + 240 + 140 + 340 + 10, grid.height, 0f)
    }

    @Test
    fun `every cell is found again at its own middle`() {
        for (index in 0 until grid.size) assertEquals(index, grid.itemAt(grid.left(index) + 50, grid.top(index) + 50))
    }

    @Test
    fun `gaps and headers hold no picture`() {
        assertEquals(-1, grid.itemAt(250f, 200f))
        assertEquals(-1, grid.itemAt(10f, 60f))
        assertEquals(0, grid.headerAt(60f))
        assertEquals(1, grid.headerAt(300f))
        assertEquals(-1, grid.headerAt(100f))
        assertEquals(4, grid.nearest(290f, 200f))
    }

    @Test
    fun `visible range covers what is drawn`() {
        val drawn = ArrayList<Int>()
        for (top in 0..700 step 7) {
            drawn.clear()
            grid.forEachCell(top.toFloat(), top + 200f, { _, _ -> }) { index, _, _ -> drawn += index }
            val visible = grid.visible(top.toFloat(), top + 200f)
            assertTrue("$top $drawn $visible", drawn.all { it in visible })
        }
    }

    @Test
    fun `an empty grid answers without failing`() {
        val empty = GridGeometry(IntArray(0), 3, 300f, 0f, 40f)
        assertEquals(-1, empty.itemAt(1f, 1f))
        assertEquals(-1, empty.nearest(1f, 1f))
        assertTrue(empty.visible(0f, 100f).isEmpty())
    }

    @Test
    fun `sections follow day month and year`() {
        val days = daysOf(listOf(picture(1, "2025-06-02"), picture(2), picture(3), picture(4, "2025-05-31"), picture(5, "2024-05-31")), utc)
        assertEquals(listOf(1, 2, 1, 1), sectionsOf(days, Grouping.DAY).counts.toList())
        assertEquals(listOf(3, 1, 1), sectionsOf(days, Grouping.MONTH).counts.toList())
        assertEquals(listOf(4, 1), sectionsOf(days, Grouping.YEAR).counts.toList())
    }

    @Test
    fun `pinching starts and ends without a jump`() {
        val near = GridGeometry(intArrayOf(500), 4, 1000f, 0f, 40f)
        val far = GridGeometry(intArrayOf(500), 6, 1000f, 0f, 40f)
        val scroll = 5000f
        val anchor = anchorAt(near, 420f, 300f + scroll)!!
        val start = place(near, anchor, 420f, 300f, near.cell, 1f, 2000f)
        assertEquals(0f, start.left, 0.1f)
        assertEquals(-scroll, start.top, 0.1f)
        val end = place(far, anchor, 420f, 300f, far.cell, 1f, 2000f)
        assertEquals(1f, end.scale, 0.001f)
        assertEquals(-scrollFor(far, anchor, 300f, 2000f), end.top, 0.1f)
    }

    @Test
    fun `blend and settle move between neighbouring densities`() {
        val cells = listOf(300f, 200f, 100f)
        assertEquals(Blend(0, 1, 0f), blend(cells, 299.99f).copy(part = 0f))
        assertEquals(1f, blend(cells, 200.01f).part, 0.01f)
        assertEquals(Blend(2, 2, 0f), blend(cells, 80f))
        assertEquals(0, settle(cells, 1, 230f))
        assertEquals(1, settle(cells, 1, 205f))
        assertEquals(2, settle(cells, 1, 170f))
    }

    @Test
    fun `pages keep their key when a new picture arrives`() {
        val items = (0L until 600).map { picture(it) }
        val before = listingOf(items, emptyList(), utc)
        val after = listingOf(listOf(picture(900)) + items, emptyList(), utc)
        assertEquals(before.pageKeys.take(2), after.pageKeys.take(2))
        assertTrue(before.pageKeys[2] != after.pageKeys[2])
        items.indices.forEach { assertEquals(items[it], before.itemsOf(before.pageOf(it))[before.placeOf(it)]) }
    }

    @Test
    fun `a stack is one cell but all pictures in the viewer`() {
        val items = (1L..6).map { picture(it) }
        val listing = listingOf(items, listOf(listOf(3L, 2L, 5L), listOf(99L, 1L)), utc)
        assertEquals(listOf(1L, 3L, 4L, 6L), listing.cells.map { it.id })
        assertEquals(listOf(1L, 3L, 2L, 5L, 4L, 6L), listing.flat.map { it.id })
        assertEquals(1, listing.cellOf(3))
        assertEquals(2, listing.cellOf(4))
        assertEquals(4, listing.flatIndex(2))
        assertEquals(listOf(3L, 2L, 5L, 6L), listing.selectedMedia(setOf(3L, 6L)).map { it.id })
    }

    @Test
    fun `dragging selects a range in both directions`() {
        val items = (1L..6).map { picture(it) }
        assertEquals(setOf(9L, 2L, 3L, 4L), selectRange(setOf(9L), items, 3, 1))
        assertEquals(setOf(1L), toggle(setOf(1L, 2L), 2L))
        assertEquals(emptySet<Long>(), toggleAll(setOf(1L, 2L), listOf(1L, 2L)))
    }
}
