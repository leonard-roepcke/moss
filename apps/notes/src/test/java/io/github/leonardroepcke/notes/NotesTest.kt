@file:Suppress("StringShouldBeRawString")

package io.github.leonardroepcke.notes

import io.github.leonardroepcke.notes.core.Draft
import io.github.leonardroepcke.notes.core.History
import io.github.leonardroepcke.notes.core.LineKind
import io.github.leonardroepcke.notes.core.Look
import io.github.leonardroepcke.notes.core.Note
import io.github.leonardroepcke.notes.core.Shelf
import io.github.leonardroepcke.notes.core.SyncStep
import io.github.leonardroepcke.notes.core.afterTyping
import io.github.leonardroepcke.notes.core.fileNameFor
import io.github.leonardroepcke.notes.core.find
import io.github.leonardroepcke.notes.core.isNamedAfter
import io.github.leonardroepcke.notes.core.planSync
import io.github.leonardroepcke.notes.core.previewOf
import io.github.leonardroepcke.notes.core.render
import io.github.leonardroepcke.notes.core.titleOf
import io.github.leonardroepcke.notes.core.toggleBox
import io.github.leonardroepcke.notes.core.toggleInline
import io.github.leonardroepcke.notes.core.toggleLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesTest {
    private val text = "# Shopping\n- [ ] **Oat** milk\n- [x] Bread\n- nuts\n\n1. go _now_"

    @Test
    fun `title and preview are plain`() {
        assertEquals("Shopping", titleOf("\n$text"))
        assertEquals("Oat milk Bread nuts go now", previewOf(text))
        assertEquals("snake_case stays", titleOf("snake_case stays"))
        assertEquals("", titleOf(" \n"))
    }

    @Test
    fun `file names are safe and unique`() {
        assertEquals("a b c.md", fileNameFor("a/b: c", emptySet()))
        assertEquals("Trip 2.md", fileNameFor("trip".replaceFirstChar(Char::uppercase), setOf("trip.md")))
        assertEquals("Note.md", fileNameFor("...", emptySet()))
        assertTrue(isNamedAfter("Trip 2.md", "Trip"))
        assertFalse(isNamedAfter("Trip2.md", "Trip"))
    }

    @Test
    fun `marks are hidden away from the cursor`() {
        val shown = render(text, null)
        assertEquals("Shopping\n\u2003\u2002Oat milk\n\u2003\u2002Bread\n\u2022 nuts\n\n1. go now", shown.text.replace("\u2022  ", "\u2022 "))
        assertEquals(listOf(false, true), shown.boxes.map { it.done })
        assertTrue(shown.spans.any { it.look == Look.BOLD && shown.text.substring(it.start, it.end) == "Oat" })
        assertTrue("**Oat**" in render(text, 12..12).text)
    }

    @Test
    fun `offsets stay valid in both directions`() = listOf(null, 0..0, 20..40).forEach { cursor ->
        val shown = render(text, cursor)
        val views = (0..text.length).map(shown::viewOffset)
        assertEquals(views.sorted(), views)
        val sources = (0..shown.text.length).map(shown::sourceOffset)
        assertEquals(sources.sorted(), sources)
        assertEquals(text.length, sources.last())
        assertEquals(shown.text.length, views.last())
    }

    @Test
    fun `enter continues a list and ends an empty one`() {
        val typed = { before: String, after: String -> afterTyping(Draft(before, before.length), Draft(after, after.length)) }
        assertEquals("- [x] a\n- [ ] ", typed("- [x] a", "- [x] a\n").text)
        assertEquals("9. a\n10. ", typed("9. a", "9. a\n").text)
        assertEquals("- a\n", typed("- a\n- ", "- a\n- \n").text)
        assertEquals("a\n", typed("a", "a\n").text)
        assertEquals("a", afterTyping(Draft("- [ ] a", 6), Draft("- [ ]a", 5)).text)
    }

    @Test
    fun `buttons switch formats on and off`() {
        assertEquals("- [x] Bread", toggleBox("- [ ] Bread", 8))
        val tasks = toggleLine(Draft("a\n- b\nc", 0, 5), LineKind.TASK)
        assertEquals("- [ ] a\n- [ ] b\nc", tasks.text)
        assertEquals("a\nb\nc", toggleLine(tasks, LineKind.TASK).text)
        assertEquals("## a", toggleLine(Draft("# a", 3), LineKind.HEADING).text)
        assertEquals("a", toggleLine(Draft("### a", 5), LineKind.HEADING).text)
        val bold = toggleInline(Draft("make it", 5, 7), "**")
        assertEquals(Draft("make **it**", 7, 9), bold)
        assertEquals(Draft("make it", 5, 7), toggleInline(bold, "**"))
    }

    @Test
    fun `search needs every word`() {
        val shelf = Shelf().with(Note(1, "a.md", "Trip", "", 1)).with(Note(2, "b.md", "Food", "", 2, pinned = true))
        val bodies = mapOf(1L to "Trip\nto the lake", 2L to "Food\nfor the trip")
        assertEquals(listOf(2L, 1L), shelf.items.map { it.id })
        assertEquals(listOf(1L), find(shelf.items, "trip LAKE", bodies::getValue).map { it.id })
        assertEquals(2, find(shelf.items, "trip", bodies::getValue).size)
    }

    @Test
    fun `undo merges quick typing`() {
        val typed = History("").push("a", "type", 0).push("ab", "type", 500).push("abc", "type", 5000)
        assertEquals("ab", typed.undo().now)
        assertEquals("", typed.undo().undo().now)
        assertEquals("abc", typed.undo().undo().redo().redo().now)
        assertFalse(typed.undo().push("x", null, 0).canRedo)
    }

    @Test
    fun `sync never loses a version`() {
        val plan = { here: String?, there: String?, before: String? ->
            val side = { value: String? -> value?.let { mapOf("n" to it) }.orEmpty() }
            planSync(side(here), side(there), side(before)).singleOrNull()
        }
        assertEquals(null, plan("1", "1", "1"))
        assertEquals(SyncStep.Same("n"), plan("1", "1", null))
        assertEquals(SyncStep.Push("n"), plan("2", "1", "1"))
        assertEquals(SyncStep.Pull("n"), plan("1", "2", "1"))
        assertEquals(SyncStep.KeepBoth("n"), plan("2", "3", "1"))
        assertEquals(SyncStep.KeepBoth("n"), plan("2", "3", null))
        assertEquals(SyncStep.DeleteThere("n"), plan(null, "1", "1"))
        assertEquals(SyncStep.Pull("n"), plan(null, "2", "1"))
        assertEquals(SyncStep.DeleteHere("n"), plan("1", null, "1"))
        assertEquals(SyncStep.Push("n"), plan("2", null, "1"))
    }
}
