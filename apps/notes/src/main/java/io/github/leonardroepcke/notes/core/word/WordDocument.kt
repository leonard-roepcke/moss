package io.github.leonardroepcke.notes.core.word

import io.github.leonardroepcke.notes.core.office.OfficePackage
import io.github.leonardroepcke.notes.core.office.XmlDocument
import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.element
import java.io.IOException

enum class ListKind { NONE, BULLET, NUMBER }

class Span(val start: Int, val end: Int, val marks: Set<Mark>)

class WordDocument private constructor(
    private val source: OfficePackage,
    private val mainPart: String,
    private val shell: XmlDocument,
    val body: Container,
    val styles: WordStyles,
    private val numbering: Numbering,
    private val nextId: Long
) {
    val canStyle: Boolean by lazy { stylesPart() != null }
    val labels: Map<Long, ListItem> by lazy { numberLabels(body.paragraphs(), styles, numbering) }
    val blocks: List<Block> by lazy { body.visible() }

    private fun copy(source: OfficePackage = this.source, body: Container = this.body, nextId: Long = this.nextId) =
        WordDocument(source, mainPart, shell, body, styles, numbering, nextId)

    fun paragraph(id: Long): Paragraph? = body.paragraphs().firstOrNull { it.id == id }

    private fun change(id: Long, edit: (XmlElement) -> XmlElement): WordDocument =
        copy(body = body.update(id) { listOf(Paragraph(it.id, edit(it.node))) })

    fun type(id: Long, start: Int, end: Int, insert: String): WordDocument = change(id) { replaceText(it, start, end, insert) }

    fun mark(id: Long, start: Int, end: Int, mark: Mark, enabled: Boolean): WordDocument = change(id) { format(it, start, end, mark, enabled) }

    fun split(id: Long, at: Int): Pair<WordDocument, Long> {
        val next = body.update(id) { paragraph ->
            val (left, right) = splitParagraph(paragraph.node, at)
            listOf(Paragraph(paragraph.id, left), Paragraph(nextId, right))
        }
        return copy(body = next, nextId = nextId + 1) to nextId
    }

    fun joinWithPrevious(id: Long): Triple<WordDocument, Long, Int>? =
        body.join(id)?.let { Triple(copy(body = it.container), it.paragraph, it.offset) }

    fun heading(id: Long): Int? = paragraph(id)?.let { styles.headingLevel(it.node.child("pPr")) }

    fun withHeading(id: Long, level: Int?): WordDocument {
        if (level == null) return change(id) { withParagraphProperty(it, "pStyle", null) }
        val existing = styles.headingId(level)
        val prepared = if (existing == null) withNewStyle(level) ?: return this else this
        return prepared.change(id) { node ->
            withParagraphProperty(node, "pStyle", element(node.sibling("pStyle"), node.sibling("val") to (existing ?: "Heading$level")))
        }
    }

    private fun stylesPart(): String? = source.relations(mainPart).values.firstOrNull { it.type == "styles" }?.target?.takeIf(source::has)

    private fun withNewStyle(level: Int): WordDocument? {
        val part = stylesPart() ?: return null
        val next = withHeadingStyle(source.xml(part) ?: return null, level)
        return WordDocument(source.with(part, next), mainPart, shell, body, WordStyles(next.root), numbering, nextId)
    }

    fun listKind(id: Long): ListKind = labels[id]?.let { if (it.bullet) ListKind.BULLET else ListKind.NUMBER } ?: ListKind.NONE

    fun withListKind(id: Long, kind: ListKind): WordDocument {
        if (kind ==
            ListKind.NONE
        ) {
            return change(id) { node -> withParagraphProperty(node, "numPr", numberSetting(node, "0").takeIf { styled(node) }) }
        }
        val neighbour = neighbourList(id, kind)
        val existing = neighbour ?: numbering.find(kind == ListKind.BULLET).takeIf { kind == ListKind.BULLET }
        val listId = existing ?: numbering.freeId().toString()
        val prepared = if (existing == null) withNewList(listId.toInt(), kind == ListKind.BULLET) else this
        return prepared.change(id) { withParagraphProperty(it, "numPr", numberSetting(it, listId)) }
    }

    private fun styled(node: XmlElement) = styles.numbering(node.child("pPr")?.child("pStyle")?.attr("val")) != null

    private fun neighbourList(id: Long, kind: ListKind): String? {
        val before = body.paragraphs().takeWhile { it.id != id }.lastOrNull() ?: return null
        return before.node.child("pPr")?.child("numPr")?.child("numId")?.attr("val")?.takeIf { listKind(before.id) == kind }
    }

    private fun numberSetting(node: XmlElement, listId: String): XmlElement {
        val value = node.sibling("val")
        return element(
            node.sibling("numPr"),
            children = listOf(element(node.sibling("ilvl"), value to "0"), element(node.sibling("numId"), value to listId))
        )
    }

    private fun withNewList(id: Int, bullet: Boolean): WordDocument {
        val existing = source.relations(mainPart).values.firstOrNull { it.type == "numbering" }?.target?.takeIf(source::has)
        val part = existing ?: "${mainPart.substringBeforeLast('/', "word")}/numbering.xml"
        val next = withList(existing?.let(source::xml) ?: emptyNumbering(), id, bullet)
        val saved = source.with(part, next)
        val linked = if (existing !=
            null
        ) {
            saved
        } else {
            saved.withContentType(part, NUMBERING_TYPE).withRelation(mainPart, NUMBERING_RELATION, "numbering.xml")
        }
        return WordDocument(linked, mainPart, shell, body, styles, Numbering(next.root), nextId)
    }

    fun spans(paragraph: Paragraph): List<Span> {
        val styleId = paragraph.node.child("pPr")?.child("pStyle")?.attr("val")
        var offset = 0
        return pieces(paragraph.node).map { piece ->
            val runStyle = piece.run?.child("rPr")?.child("rStyle")?.attr("val")
            val marks = Mark.entries.filterTo(mutableSetOf()) { mark ->
                hasMark(piece.run, mark) ?: (runStyle != null && styles.mark(runStyle, mark) || styles.mark(styleId, mark))
            }
            Span(offset, offset + piece.text.length, marks).also { offset = it.end }
        }
    }

    fun images(paragraph: Paragraph): List<String> {
        val ids = paragraph.node.descendants().filter { it.local == "blip" || it.local == "imagedata" }
            .mapNotNull { it.attr("embed") ?: it.attr("r:id") }.distinct().toList()
        if (ids.isEmpty()) return ids
        val relations = source.relations(mainPart)
        return ids.mapNotNull { relations[it]?.takeIf { relation -> relation.type == "image" }?.target }
    }

    fun part(name: String): ByteArray? = source.bytes(name)

    fun toPackage(): OfficePackage = source.with(mainPart, shell.withRoot(shell.root.replacingBody(body.node)))

    fun limits(): Set<WordLimit> = wordLimits(source, mainPart)

    companion object {
        fun open(source: OfficePackage): WordDocument {
            val mainPart = source.mainPart("word/document.xml")
            val shell = source.xml(mainPart) ?: throw IOException("This is not a Word document")
            val body = shell.root.child("body") ?: throw IOException("This is not a Word document")
            val relations = source.relations(mainPart).values
            val part = { type: String -> relations.firstOrNull { it.type == type }?.target?.let(source::xml)?.root }
            val container = BlockReader().read(body)
            return WordDocument(source, mainPart, shell, container, WordStyles(part("styles")), Numbering(part("numbering")), Long.MAX_VALUE / 2)
        }
    }
}

private fun XmlElement.replacingBody(body: XmlElement): XmlElement = withChildren(
    children.map { if (it is XmlElement && it.local == "body") body else it }
)

enum class WordLimit { HEADERS, FOOTNOTES, COMMENTS, CHARTS, SHAPES, FORMULAS, OBJECTS, TRACKED_CHANGES, SIGNATURE, MACROS }

private val limitMarks = mapOf(
    WordLimit.CHARTS to listOf("<c:chart ", "<dgm:relIds"),
    WordLimit.SHAPES to listOf("<wps:wsp", "<wpg:wgp", "<v:shape ", "<v:rect ", "<v:textbox"),
    WordLimit.FORMULAS to listOf("<m:oMath"),
    WordLimit.OBJECTS to listOf("<o:OLEObject"),
    WordLimit.TRACKED_CHANGES to listOf("<w:ins ", "<w:del "),
    WordLimit.COMMENTS to listOf("<w:commentReference"),
    WordLimit.FOOTNOTES to listOf("<w:footnoteReference", "<w:endnoteReference"),
    WordLimit.HEADERS to listOf("<w:headerReference", "<w:footerReference")
)

private fun wordLimits(source: OfficePackage, mainPart: String): Set<WordLimit> {
    val text = source.bytes(mainPart)?.decodeToString().orEmpty()
    val found = limitMarks.filterValues { marks -> marks.any { it in text } }.keys
    val signed = source.names.any { it.startsWith("_xmlsignatures/") }
    val macros = source.names.any { it.endsWith("vbaProject.bin") }
    return found + setOfNotNull(WordLimit.SIGNATURE.takeIf { signed }, WordLimit.MACROS.takeIf { macros })
}
