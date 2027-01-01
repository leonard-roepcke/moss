package io.github.leonardroepcke.notes.core.word

import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.XmlNode
import io.github.leonardroepcke.notes.core.office.element
import io.github.leonardroepcke.notes.core.office.textNode

const val OBJECT_MARK = '\uFFFC'

enum class Mark(val tag: String) { BOLD("b"), ITALIC("i"), UNDERLINE("u"), STRIKE("strike") }

class Piece(val text: String, val run: XmlElement?)

private val transparent = setOf("hyperlink", "ins", "moveTo", "smartTag", "sdt", "sdtContent", "fldSimple", "customXml", "dir", "bdo")
private val objects = setOf("drawing", "pict", "object", "AlternateContent", "footnoteReference", "endnoteReference", "ruby", "sym", "ptab")
private val formulas = setOf("oMath", "oMathPara")
private val runOrder = listOf(
    "rStyle", "rFonts", "b", "bCs", "i", "iCs", "caps", "smallCaps", "strike", "dstrike", "outline", "shadow", "emboss", "imprint",
    "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing", "w", "kern", "position", "sz", "szCs", "highlight", "u", "effect"
)

private fun leafText(node: XmlElement): String? = when (node.local) {
    "t" -> node.text
    "tab" -> "\t"
    "br" -> if ((node.attr("type") ?: "textWrapping") == "textWrapping") "\n" else null
    "cr" -> "\n"
    "noBreakHyphen" -> "\u2011"
    "softHyphen" -> "\u00AD"
    in objects -> OBJECT_MARK.toString()
    else -> null
}

fun pieces(paragraph: XmlElement): List<Piece> {
    val found = mutableListOf<Piece>()
    visit(paragraph) { piece, _ ->
        found += piece
        null
    }
    return found
}

fun paragraphText(paragraph: XmlElement): String = pieces(paragraph).joinToString("") { it.text }

private fun visit(node: XmlElement, change: (Piece, XmlElement) -> List<XmlNode>?): XmlElement {
    var changed = false
    val next = node.children.flatMap { child ->
        val replaced = (child as? XmlElement)?.let { visitChild(node, it, change) }
        if (replaced != null) changed = true
        replaced ?: listOf(child)
    }
    return if (changed) node.withChildren(next) else node
}

private fun visitChild(parent: XmlElement, child: XmlElement, change: (Piece, XmlElement) -> List<XmlNode>?): List<XmlNode>? {
    if (parent.local == "r") return leafText(child)?.takeIf { it.isNotEmpty() }?.let { change(Piece(it, parent), child) }
    if (child.local in formulas) return change(Piece(OBJECT_MARK.toString(), null), child)
    if (child.local != "r" && child.local !in transparent) return null
    return visit(child, change).takeIf { it !== child }?.let { listOf(it) }
}

private fun XmlElement.word(local: String): String = if (prefix.isEmpty()) local else "$prefix:$local"

private fun textNodes(owner: XmlElement, text: String): List<XmlNode> {
    val parts = Regex("""[\t\n]|[^\t\n]+""").findAll(text).map { it.value }
    return parts.map { part ->
        when (part) {
            "\t" -> element(owner.word("tab"))
            "\n" -> element(owner.word("br"))
            else -> element(owner.word("t"), "xml:space" to "preserve", children = listOf(textNode(part)))
        }
    }.toList()
}

fun replaceText(paragraph: XmlElement, start: Int, end: Int, insert: String): XmlElement {
    val target = insertionPiece(pieces(paragraph), start, insert)
    var offset = 0
    var index = 0
    val next = visit(paragraph) { piece, node ->
        val from = offset
        val until = from + piece.text.length
        offset = until
        val holds = index++ == target
        val touched = from < end && until > start
        when {
            !holds && !touched -> null
            node.local == "t" -> editedText(paragraph, piece.text, start - from, end - from, if (holds) insert else "")
            else -> {
                val kept = if (touched) emptyList() else listOf(node)
                val added = inserted(paragraph, piece, if (holds) insert else "")
                if (start <= from) added + kept else kept + added
            }
        }
    }
    return if (target < 0 && insert.isNotEmpty()) next.withChildren(next.children + newRun(next, insert, lastTextRun(paragraph))) else next
}

private fun lastTextRun(paragraph: XmlElement): XmlElement? = pieces(paragraph).lastOrNull { it.text != OBJECT_MARK.toString() }?.run

private fun insertionPiece(pieces: List<Piece>, start: Int, insert: String): Int {
    if (insert.isEmpty() || pieces.isEmpty()) return -1
    var offset = 0
    pieces.forEachIndexed { i, piece ->
        offset += piece.text.length
        val atEnd = i == pieces.lastIndex && offset == start && piece.text == OBJECT_MARK.toString()
        if (offset >= start) return if (atEnd) -1 else i
    }
    return -1
}

private fun editedText(owner: XmlElement, text: String, start: Int, end: Int, insert: String): List<XmlNode> {
    val from = start.coerceIn(0, text.length)
    return textNodes(owner, text.substring(0, from) + insert + text.substring(end.coerceIn(from, text.length)))
}

private fun inserted(paragraph: XmlElement, piece: Piece, insert: String): List<XmlNode> = when {
    insert.isEmpty() -> emptyList()
    piece.run == null -> listOf(newRun(paragraph, insert))
    else -> textNodes(paragraph, insert)
}

private fun newRun(paragraph: XmlElement, text: String, like: XmlElement? = null): XmlElement {
    val properties =
        like?.child("rPr")
            ?: paragraph.child("pPr")?.child("rPr")?.let { mark -> mark.withChildren(mark.elements.filter { it.local in runOrder }.toList()) }
    return element(paragraph.word("r"), children = listOfNotNull(properties) + textNodes(paragraph, text))
}

private fun length(node: XmlElement, parent: XmlElement?): Int = when {
    parent?.local == "r" -> leafText(node)?.length ?: 0
    node.local in formulas -> 1
    node.local == "r" || node.local == "p" || node.local in transparent -> node.elements.sumOf { length(it, node) }
    else -> 0
}

private fun split(node: XmlElement, at: Int): Pair<XmlElement?, XmlElement?> {
    val total = length(node, null)
    if (at <= 0) return null to node
    if (at >= total) return node to null
    val left = mutableListOf<XmlNode>()
    val right = mutableListOf<XmlNode>()
    var offset = 0
    node.children.forEach { child ->
        val size = (child as? XmlElement)?.let { length(it, node) } ?: 0
        val until = offset + size
        when {
            isProperties(child) -> {
                left += child
                right += child
            }
            until <= at && offset < at -> left += child
            offset >= at -> right += child
            node.local == "r" && child is XmlElement -> {
                left += textNodes(node, leafText(child).orEmpty().take(at - offset))
                right += textNodes(node, leafText(child).orEmpty().drop(at - offset))
            }
            child is XmlElement && child.local == "sdt" -> left += child
            child is XmlElement -> split(child, at - offset).let { (first, second) ->
                first?.let { left += it }
                second?.let { right += it }
            }
        }
        offset = until
    }
    return node.withChildren(left) to node.withChildren(right)
}

private fun isProperties(node: XmlNode): Boolean = node is XmlElement && node.local in setOf("rPr", "pPr", "sdtPr")

fun splitParagraph(paragraph: XmlElement, at: Int): Pair<XmlElement, XmlElement> {
    val total = length(paragraph, null)
    val properties = paragraph.child("pPr")
    val leftProperties = properties?.withChildren(properties.children.filterNot { it is XmlElement && it.local == "sectPr" })
    val (left, right) = split(paragraph, at)
    val fresh = element(paragraph.name.full)
    val rightProperties = if (at >= total && headingStyle(properties)) properties?.let { withoutChild(it, "pStyle") } else properties
    return withProperties(left ?: fresh, leftProperties) to withProperties(right?.let(::withoutIds) ?: fresh, rightProperties)
}

private fun headingStyle(properties: XmlElement?): Boolean =
    properties?.child("pStyle")?.attr("val").orEmpty().let { it.startsWith("Heading") || it.startsWith("berschrift") || it == "Title" }

private fun withoutIds(paragraph: XmlElement): XmlElement =
    paragraph.attributes().map {
        it.first
    }.filter { it.endsWith(":paraId") || it.endsWith(":textId") }.fold(paragraph) { node, key -> node.withAttr(key, null) }

private fun withoutChild(node: XmlElement, local: String) = node.withChildren(node.children.filterNot { it is XmlElement && it.local == local })

private fun withProperties(paragraph: XmlElement, properties: XmlElement?): XmlElement {
    val rest = paragraph.children.filterNot { it is XmlElement && it.local == "pPr" }
    return paragraph.withChildren(listOfNotNull(properties) + rest)
}

fun joinParagraphs(first: XmlElement, second: XmlElement): XmlElement? {
    if (second.child("pPr")?.child("sectPr") != null || first.child("pPr")?.child("sectPr") != null) return null
    val base = if (length(first, null) == 0 && first.child("pPr") == null) withProperties(first, second.child("pPr")) else first
    return base.withChildren(base.children + second.children.filterNot { it is XmlElement && it.local == "pPr" })
}

fun hasMark(run: XmlElement?, mark: Mark): Boolean? {
    val value = run?.child("rPr")?.child(mark.tag) ?: return null
    return (value.attr("val") ?: "true") !in setOf("0", "false", "off", "none")
}

fun format(paragraph: XmlElement, start: Int, end: Int, mark: Mark, enabled: Boolean): XmlElement = formatChildren(
    paragraph,
    start,
    end,
    mark,
    enabled
)

private fun formatChildren(node: XmlElement, start: Int, end: Int, mark: Mark, enabled: Boolean): XmlElement {
    var offset = 0
    return node.withChildren(
        node.children.flatMap { child ->
            val size = (child as? XmlElement)?.let { length(it, node) } ?: 0
            val from = offset
            offset += size
            when {
                child !is XmlElement || size == 0 || from >= end || offset <= start -> listOf(child)
                child.local == "r" -> formatRun(child, start - from, end - from, mark, enabled)
                child.local in transparent -> listOf(formatChildren(child, start - from, end - from, mark, enabled))
                else -> listOf(child)
            }
        }
    )
}

private fun formatRun(run: XmlElement, start: Int, end: Int, mark: Mark, enabled: Boolean): List<XmlElement> {
    val (before, rest) = split(run, start)
    val (inside, after) = rest?.let { split(it, end - start.coerceAtLeast(0)) } ?: (null to null)
    return listOfNotNull(before, inside?.let { withMark(it, mark, enabled) }, after)
}

private fun withMark(run: XmlElement, mark: Mark, enabled: Boolean): XmlElement {
    val properties = run.child("rPr") ?: element(run.word("rPr"))
    val kept = properties.children.filterNot { it is XmlElement && it.local == mark.tag }
    val value = when {
        mark == Mark.UNDERLINE -> element(run.word(mark.tag), run.word("val") to if (enabled) "single" else "none")
        enabled -> element(run.word(mark.tag))
        else -> element(run.word(mark.tag), run.word("val") to "0")
    }
    val rank = runOrder.indexOf(mark.tag)
    val at = kept.indexOfFirst { it is XmlElement && (runOrder.indexOf(it.local).let { order -> order < 0 || order > rank }) }
    val next = if (at < 0) kept + value else kept.take(at) + value + kept.drop(at)
    return run.withChildren(listOf(properties.withChildren(next)) + run.children.filterNot { it === run.child("rPr") })
}

fun withParagraphProperty(paragraph: XmlElement, local: String, value: XmlElement?): XmlElement {
    val properties = paragraph.child("pPr") ?: element(paragraph.word("pPr"))
    val kept = properties.children.filterNot { it is XmlElement && it.local == local }
    val rank = paragraphOrder.indexOf(local)
    val at = kept.indexOfFirst { it is XmlElement && (paragraphOrder.indexOf(it.local).let { order -> order < 0 || order > rank }) }
    val next = when {
        value == null -> kept
        at < 0 -> kept + value
        else -> kept.take(at) + value + kept.drop(at)
    }
    return withProperties(paragraph, properties.withChildren(next))
}

private val paragraphOrder = listOf("pStyle", "keepNext", "keepLines", "pageBreakBefore", "framePr", "widowControl", "numPr")
