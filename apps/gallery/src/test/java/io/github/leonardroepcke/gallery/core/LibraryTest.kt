package io.github.leonardroepcke.gallery.core

import io.github.leonardroepcke.gallery.data.decodeLibrary
import io.github.leonardroepcke.gallery.data.encodeLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LibraryTest {
    private val photos = (1L..5).map { picture(it, seconds = it * 100) }
    private val library = Library().createAlbum("Holiday", photos.take(3)).favourite(listOf(photos[1]), true).hide(listOf(photos[4]), true)
        .stack(listOf(photos[0], photos[1]))

    @Test
    fun `a picture can be in several albums`() {
        val more = library.createAlbum("Family", listOf(photos[0]))
        assertEquals(listOf(listOf(1L, 2L, 3L), listOf(1L)), more.albums.map { it.photos })
        assertEquals(listOf(2L, 3L), more.removeFrom(1, listOf(photos[0])).albums[0].photos)
        assertEquals(listOf(1L, 2L, 3L, 4L), more.addTo(1, photos.take(4)).albums[0].photos)
    }

    @Test
    fun `it survives saving`() = assertEquals(library, decodeLibrary(encodeLibrary(library)))

    @Test
    fun `unused keys are dropped`() {
        val cleared = library.deleteAlbum(1).favourite(photos, false).hide(photos, false)
        assertEquals(setOf(1L, 2L), cleared.keys.keys)
    }

    @Test
    fun `a renamed file with the same id stays linked`() {
        val renamed = photos.map { if (it.id == 1L) it.copy(name = "Beach.jpg") else it }
        val linked = library.relink(renamed)
        assertEquals(library.albums, linked.albums)
        assertEquals("Beach.jpg", linked.keys.getValue(1).name)
    }

    @Test
    fun `files indexed again under new ids are found`() {
        val again = photos.map { it.copy(id = it.id + 100, folder = "Moved") }
        val linked = library.relink(again)
        assertEquals(listOf(101L, 102L, 103L), linked.albums[0].photos)
        assertEquals(setOf(102L), linked.favourites)
        assertEquals(setOf(105L), linked.hidden)
        assertEquals(listOf(listOf(101L, 102L)), linked.stacks)
        assertEquals(linked.keys.keys, linked.keys.values.map { it.id }.toSet())
    }

    @Test
    fun `swapped ids do not mix up pictures`() {
        val swapped = photos.map { it.copy(id = 6 - it.id) }
        val linked = library.relink(swapped)
        assertEquals(listOf(5L, 4L, 3L), linked.albums[0].photos)
        assertEquals(setOf(1L), linked.hidden)
    }

    @Test
    fun `a reused id never shows a strange picture`() {
        val stranger = Media(1, "other.png", "Downloads", "image/png", 5, 5, 5, 1, 1, 0, 0)
        val linked = library.relink(listOf(stranger))
        assertFalse(1L in linked.albums[0].photos)
        assertEquals(3, linked.albums[0].photos.size)
        val back = linked.relink(photos)
        assertEquals(listOf(1L, 2L, 3L), back.albums[0].photos)
    }

    @Test
    fun `an import joins albums with the same name`() {
        val phone = photos.map { it.copy(id = it.id + 10) }
        val own = Library().createAlbum("Holiday", listOf(phone[3])).createAlbum("Work", listOf(phone[4]))
        val loaded = decodeLibrary(encodeLibrary(library)).relink(phone, foreign = true)
        val merged = own.merge(loaded)
        assertEquals(listOf("Holiday", "Work"), merged.albums.map { it.name })
        assertEquals(listOf(14L, 11L, 12L, 13L), merged.albums[0].photos)
        assertEquals(setOf(12L), merged.favourites)
    }

    @Test
    fun `imported pictures that are missing stay separate`() {
        val loaded = library.relink(emptyList(), foreign = true)
        assertTrue(loaded.albums[0].photos.all { it < 0 })
        val merged = loaded.merge(Library().createAlbum("Other", listOf(picture(77))).relink(emptyList(), foreign = true))
        assertTrue(merged.albums[1].photos.none { it in merged.albums[0].photos })
        assertEquals("IMG_77.jpg", merged.keys.getValue(merged.albums[1].photos.single()).name)
    }

    @Test
    fun `similar shots close in time become a series`() {
        val hashes = mapOf(1L to 0b1111L, 2L to 0b1110L, 3L to 0b0111L, 4L to -1L, 5L to -1L)
        assertEquals(listOf(listOf(1L, 2L, 3L), listOf(4L, 5L)), series(photos.map { it.copy(taken = it.id * 1000) }) { hashes[it.id] })
        assertEquals(emptyList<List<Long>>(), series(photos) { hashes[it.id] })
        val split = library.unstack(listOf(photos[0], photos[1]))
        assertEquals(listOf(listOf(4L, 5L)), allStacks(photos.map { it.copy(taken = it.id * 1000) }, split, true) { hashes[it.id] })
    }

    @Test
    fun `the hash sees light falling to the right`() {
        val falling = ShortArray(64 * 64) { ((63 - it % 64) / 2).toShort() }
        assertEquals(-1L, differenceHash(falling, 64))
        assertEquals(0L, differenceHash(ShortArray(64 * 64), 64))
    }

    @Test
    fun `search understands dates albums and folders`() {
        val items = listOf(picture(1, "2025-06-14"), picture(2, "2025-06-02"), picture(3, "2024-06-14"), picture(4, "2024-01-01", mime = "video/mp4"))
        val today = LocalDate.parse("2025-06-15")
        val own = Library().createAlbum("Trip 2023", listOf(items[3]))
        val found = { text: String -> search(text, items, own, today, utc).map { it.id } }
        assertEquals(listOf(1L, 2L, 3L), found("june"))
        assertEquals(listOf(1L, 2L), found("Juni 2025"))
        assertEquals(listOf(1L), found("14.6.2025"))
        assertEquals(listOf(1L), found("yesterday"))
        assertEquals(listOf(1L, 3L), found("14 jun"))
        assertEquals(listOf(3L, 4L), found("2024"))
        assertEquals(listOf(4L), found("trip 2023"))
        assertEquals(listOf(4L), found("trip"))
        assertEquals(listOf(4L), found("videos"))
        assertEquals(listOf(1L, 2L, 3L, 4L), found("camera"))
        assertEquals(emptyList<Long>(), found(" "))
    }
}
