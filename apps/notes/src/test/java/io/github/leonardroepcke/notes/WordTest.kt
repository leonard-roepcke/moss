@file:Suppress("StringShouldBeRawString")

package io.github.leonardroepcke.notes

import io.github.leonardroepcke.notes.core.office.OfficePackage
import io.github.leonardroepcke.notes.core.office.parseXml
import io.github.leonardroepcke.notes.core.word.Container
import io.github.leonardroepcke.notes.core.word.ListKind
import io.github.leonardroepcke.notes.core.word.Mark
import io.github.leonardroepcke.notes.core.word.WordDocument
import io.github.leonardroepcke.notes.core.word.WordLimit
import io.github.leonardroepcke.notes.core.word.format
import io.github.leonardroepcke.notes.core.word.joinParagraphs
import io.github.leonardroepcke.notes.core.word.numberText
import io.github.leonardroepcke.notes.core.word.paragraphText
import io.github.leonardroepcke.notes.core.word.replaceText
import io.github.leonardroepcke.notes.core.word.splitParagraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NAMESPACE = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""

class WordTest {
    private fun paragraph(content: String) = parseXml("<w:p $NAMESPACE>$content</w:p>").root

    private val mixed = paragraph(
        "<w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:bookmarkStart w:id=\"1\" w:name=\"x\"/><w:r><w:t>Hello </w:t></w:r>" +
            "<w:hyperlink w:anchor=\"y\"><w:r><w:rPr><w:i/></w:rPr><w:t>big</w:t></w:r></w:hyperlink>" +
            "<w:bookmarkEnd w:id=\"1\"/><w:r><w:tab/><w:t>world</w:t></w:r>"
    )

    private fun WordDocument.find(text: String) = body.paragraphs().first { paragraphText(it.node) == text }

    private fun open(name: String) = WordDocument.open(OfficePackage(fixture(name)))

    @Test
    fun `typing keeps links and bookmarks`() {
        val next = replaceText(mixed, 9, 9, "ger")
        assertEquals("Hello bigger\tworld", paragraphText(next))
        assertTrue("<w:t xml:space=\"preserve\">bigger</w:t></w:r></w:hyperlink><w:bookmarkEnd w:id=\"1\"/>" in next.toString())
    }

    @Test
    fun `every replacement gives the same text as a plain string`() {
        val text = paragraphText(mixed)
        for (start in 0..text.length) {
            for (end in start..text.length) {
                assertEquals(text.replaceRange(start, end, "x\ty"), paragraphText(replaceText(mixed, start, end, "x\ty")))
                assertEquals(text.removeRange(start, end), paragraphText(replaceText(mixed, start, end, "")))
            }
        }
    }

    @Test
    fun `text can be typed around an object`() {
        val note = paragraph("<w:r><w:t>a</w:t></w:r><w:r><w:rPr><w:vertAlign w:val=\"superscript\"/></w:rPr><w:footnoteReference w:id=\"2\"/></w:r>")
        val next = replaceText(note, 2, 2, "b")
        assertEquals("a\uFFFCb", paragraphText(next))
        assertTrue(next.toString().endsWith("<w:r><w:t xml:space=\"preserve\">b</w:t></w:r></w:p>"))
        assertEquals("z", paragraphText(replaceText(paragraph(""), 0, 0, "z")))
    }

    @Test
    fun `every split loses nothing and joins again`() {
        val text = paragraphText(mixed)
        for (at in 0..text.length) {
            val (left, right) = splitParagraph(mixed, at)
            assertEquals(text.take(at), paragraphText(left))
            assertEquals(text.drop(at), paragraphText(right))
            assertEquals(1, Regex("bookmarkStart").findAll(left.toString() + right).count())
            assertEquals(text, paragraphText(requireNotNull(joinParagraphs(left, right))))
        }
    }

    @Test
    fun `a paragraph after a heading is plain`() {
        val (_, right) = splitParagraph(mixed, paragraphText(mixed).length)
        assertFalse("Heading1" in right.toString())
    }

    @Test
    fun `formatting touches only the selection`() {
        val next = format(mixed, 3, 8, Mark.BOLD, true)
        assertEquals(paragraphText(mixed), paragraphText(next))
        assertTrue(
            "<w:t xml:space=\"preserve\">Hel</w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">lo </w:t></w:r>" in next.toString()
        )
        assertTrue("<w:rPr><w:b/><w:i/></w:rPr><w:t xml:space=\"preserve\">bi</w:t>" in next.toString())
    }

    @Test
    fun `an unchanged document is saved unchanged`() = listOf("trip.docx", "trip-libreoffice.docx").forEach { name ->
        val source = OfficePackage(fixture(name))
        assertEquals(emptySet<String>(), changedParts(source, saved(WordDocument.open(source).toPackage(), "same-$name")))
    }

    @Test
    fun `structure is understood`() = listOf("trip.docx", "trip-libreoffice.docx").forEach { name ->
        val document = open(name)
        assertEquals(name, 0, document.heading(document.find("Trip plan").id))
        assertEquals(name, 1, document.heading(document.find("What we need").id))
        assertEquals(name, ListKind.BULLET, document.listKind(document.find("Water").id))
        assertEquals(name, "2.", document.labels[document.find("Eat").id]?.label)
        assertEquals(name, 1, document.blocks.filterIsInstance<Container>().size)
        assertEquals(name, 1, document.body.paragraphs().sumOf { document.images(it).size })
        assertTrue(name, WordLimit.HEADERS in document.limits())
        val meeting = document.find("We meet at nine near the old mill, rain or shine.")
        assertEquals(name, setOf(Mark.BOLD), document.spans(meeting).first { it.start == 11 }.marks)
    }

    @Test
    fun `edits survive saving and only the text part changes`() = listOf("trip.docx", "trip-libreoffice.docx").forEach { name ->
        val source = OfficePackage(fixture(name))
        val document = WordDocument.open(source)
        val meeting = document.find("We meet at nine near the old mill, rain or shine.").id
        val cell = document.find("Tickets").id
        val (split, second) = document.type(meeting, 11, 15, "ten").type(cell, 7, 7, " & fun <3").split(meeting, 14)
        val copy = saved(split.mark(second, 0, 5, Mark.UNDERLINE, true).toPackage(), "edited-$name")
        assertEquals(setOf("word/document.xml"), changedParts(source, copy))
        val reopened = WordDocument.open(copy)
        assertNotNull(reopened.find("We meet at ten"))
        assertNotNull(reopened.find("Tickets & fun <3"))
        assertEquals(document.images(document.body.paragraphs().first { document.images(it).isNotEmpty() }).size, 1)
    }

    @Test
    fun `lists and headings can be added`() = listOf("trip.docx", "trip-libreoffice.docx").forEach { name ->
        val document = open(name)
        val last = document.body.paragraphs().last { paragraphText(it.node).startsWith("Übrigens") }.id
        val (longer, added) = document.split(last, 9)
        val next = longer.withListKind(last, ListKind.NUMBER).withListKind(added, ListKind.NUMBER).withHeading(document.find("Ben").id, 3)
        val reopened = WordDocument.open(saved(next.toPackage(), "lists-$name"))
        val labels = reopened.body.paragraphs().toList().takeLast(3).mapNotNull { reopened.labels[it.id]?.label }
        assertEquals(listOf("1.", "2."), labels)
        assertEquals(3, reopened.heading(reopened.find("Ben").id))
        assertEquals(ListKind.NONE, reopened.withListKind(reopened.find("Water").id, ListKind.NONE).let { it.listKind(it.find("Water").id) })
    }

    @Test
    fun `joining stops at a table`() {
        val document = open("trip.docx")
        assertNull(document.joinWithPrevious(document.find("Costs").id))
        val (joined, _, offset) = requireNotNull(document.joinWithPrevious(document.find("Bread").id))
        assertEquals(5, offset)
        assertNotNull(joined.find("WaterBread"))
    }

    @Test
    fun `numbers are written in every style`() {
        assertEquals(
            listOf("xiv", "XIV", "n", "AB"),
            listOf(numberText(14, "lowerRoman"), numberText(14, "upperRoman"), numberText(14, "lowerLetter"), "AB")
        )
    }
}
