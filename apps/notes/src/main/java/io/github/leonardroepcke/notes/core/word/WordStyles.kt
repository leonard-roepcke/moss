package io.github.leonardroepcke.notes.core.word

import io.github.leonardroepcke.notes.core.office.XmlDocument
import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.XmlNode
import io.github.leonardroepcke.notes.core.office.element
import io.github.leonardroepcke.notes.core.office.parseXml

const val TITLE_LEVEL = 0
private const val MAX_DEPTH = 12

class WordStyles(root: XmlElement?) {
    private val byId = root?.all("style").orEmpty().associateBy { it.attr("styleId").orEmpty() }

    private fun chain(id: String?): Sequence<XmlElement> = generateSequence(id?.let(byId::get)) { style ->
        style.child("basedOn")?.attr("val")?.let(byId::get)
    }.take(MAX_DEPTH)

    fun mark(styleId: String?, mark: Mark): Boolean = chain(styleId).firstNotNullOfOrNull { hasMark(it, mark) } ?: false

    fun headingLevel(properties: XmlElement?): Int? {
        val own = properties?.child("outlineLvl")?.attr("val")?.toIntOrNull()
        val styleId = properties?.child("pStyle")?.attr("val")
        val name = nameOf(byId[styleId])
        if (name == "title") return TITLE_LEVEL
        val level = own ?: chain(styleId).firstNotNullOfOrNull { it.child("pPr")?.child("outlineLvl")?.attr("val")?.toIntOrNull() }
        val named = Regex("heading (\\d)").matchEntire(name)?.groupValues?.get(1)?.toInt()
        return named ?: level?.takeIf { it in 0..8 }?.plus(1)
    }

    fun numbering(styleId: String?): XmlElement? = chain(styleId).firstNotNullOfOrNull { it.child("pPr")?.child("numPr") }

    fun headingId(level: Int): String? = byId.entries.firstOrNull { nameOf(it.value) == "heading $level" }?.key

    private fun nameOf(style: XmlElement?): String = style?.child("name")?.attr("val").orEmpty().lowercase()

    fun isUsed(id: String): Boolean = id in byId
}

private fun <T> Sequence<T>?.orEmpty(): Sequence<T> = this ?: emptySequence()

fun withHeadingStyle(styles: XmlDocument, level: Int): XmlDocument {
    val root = styles.root
    val value = root.word("val")

    fun part(local: String, content: String) = element(root.word(local), value to content)
    val size = listOf("32", "28", "24")[(level - 1).coerceIn(0, 2)]
    val spacing = element(root.word("spacing"), root.word("before") to "240", root.word("after") to "120")
    val style = element(
        root.word("style"),
        root.word("type") to "paragraph",
        root.word("styleId") to "Heading$level",
        children = listOf(
            part("name", "heading $level"),
            element(root.word("pPr"), children = listOf(element(root.word("keepNext")), spacing, part("outlineLvl", "${level - 1}"))),
            element(root.word("rPr"), children = listOf(element(root.word("b")), part("sz", size)))
        )
    )
    return styles.withRoot(root.withChildren(root.children + style))
}

class Level(val format: String, val text: String, val start: Int)

class Numbering(root: XmlElement?) {
    private val abstracts = root?.all("abstractNum").orEmpty().associateBy { it.attr("abstractNumId").orEmpty() }
    private val numbers = root?.all("num").orEmpty().associateBy { it.attr("numId").orEmpty() }

    fun level(numId: String, level: Int): Level? {
        val number = numbers[numId] ?: return null
        val override = number.all("lvlOverride").firstOrNull { it.attr("ilvl") == "$level" }
        val definition =
            override?.child("lvl") ?: abstracts[number.child("abstractNumId")?.attr("val")]?.all("lvl")?.firstOrNull { it.attr("ilvl") == "$level" }
        val start = override?.child("startOverride")?.attr("val")?.toIntOrNull() ?: definition?.child("start")?.attr("val")?.toIntOrNull() ?: 1
        return definition?.let { Level(it.child("numFmt")?.attr("val") ?: "decimal", it.child("lvlText")?.attr("val").orEmpty(), start) }
    }

    fun find(bullet: Boolean): String? = numbers.keys.firstOrNull { id -> level(id, 0)?.let { (it.format == "bullet") == bullet } == true }

    fun freeId(): Int = (numbers.keys + abstracts.keys).mapNotNull { it.toIntOrNull() }.maxOrNull()?.plus(1) ?: 1
}

const val NUMBERING_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"
const val NUMBERING_RELATION = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering"

fun emptyNumbering(): XmlDocument = parseXml(
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"></w:numbering>"""
)

fun withList(numbering: XmlDocument, id: Int, bullet: Boolean): XmlDocument {
    val root = numbering.root
    val value = root.word("val")
    val levels = (0..8).map { level ->
        val indent = element(root.word("ind"), root.word("left") to "${720 + level * 360}", root.word("hanging") to "360")
        element(
            root.word("lvl"),
            root.word("ilvl") to "$level",
            children = listOf(
                element(root.word("start"), value to "1"),
                element(root.word("numFmt"), value to if (bullet) "bullet" else "decimal"),
                element(root.word("lvlText"), value to if (bullet) "\u2022" else "%${level + 1}."),
                element(root.word("lvlJc"), value to "left"),
                element(root.word("pPr"), children = listOf(indent))
            )
        )
    }
    val kind = element(root.word("multiLevelType"), value to "hybridMultilevel")
    val definition = element(root.word("abstractNum"), root.word("abstractNumId") to "$id", children = listOf<XmlNode>(kind) + levels)
    val number = element(root.word("num"), root.word("numId") to "$id", children = listOf(element(root.word("abstractNumId"), value to "$id")))
    val firstNumber =
        root.children.indexOfFirst { it is XmlElement && it.local in setOf("num", "numIdMacAtCleanup") }.let {
            if (it < 0) root.children.size else it
        }
    val afterNumbers = root.children.indexOfLast { it is XmlElement && it.local == "num" }.let { if (it < 0) firstNumber else it + 1 }
    val next =
        root.children.take(firstNumber) + definition + root.children.subList(firstNumber, afterNumbers) + number + root.children.drop(afterNumbers)
    return numbering.withRoot(root.withChildren(next))
}

private fun XmlElement.word(local: String): String = sibling(local)

class ListItem(val label: String, val level: Int, val bullet: Boolean)

fun numberLabels(paragraphs: Sequence<Paragraph>, styles: WordStyles, numbering: Numbering): Map<Long, ListItem> {
    val counters = HashMap<String, IntArray>()
    val levels = HashMap<Pair<String, Int>, Level?>()
    val levelOf = { id: String, level: Int -> levels.getOrPut(id to level) { numbering.level(id, level) } }
    return buildMap {
        paragraphs.forEach { paragraph ->
            val properties = paragraph.node.child("pPr") ?: return@forEach
            val setting = properties.child("numPr") ?: styles.numbering(properties.child("pStyle")?.attr("val")) ?: return@forEach
            val id = setting.child("numId")?.attr("val")?.takeIf { it != "0" } ?: return@forEach
            val level = setting.child("ilvl")?.attr("val")?.toIntOrNull()?.coerceIn(0, 8) ?: 0
            val definition = levelOf(id, level) ?: return@forEach
            val counter = counters.getOrPut(id) { IntArray(9) }
            counter[level] = if (counter[level] == 0) definition.start else counter[level] + 1
            counter.fill(0, level + 1)
            put(paragraph.id, ListItem(label(definition, counter) { levelOf(id, it) }, level, definition.format == "bullet"))
        }
    }
}

private fun label(definition: Level, counter: IntArray, levelOf: (Int) -> Level?): String {
    if (definition.format == "bullet") return "\u2022"
    if (definition.format == "none") return ""
    return Regex("%(\\d)").replace(definition.text) { match ->
        val at = match.groupValues[1].toInt() - 1
        val level = levelOf(at)
        numberText(counter.getOrElse(at) { 1 }.coerceAtLeast(level?.start ?: 1), level?.format ?: "decimal")
    }
}

fun numberText(number: Int, format: String): String = when (format) {
    "lowerLetter" -> letters(number).lowercase()
    "upperLetter" -> letters(number)
    "lowerRoman" -> roman(number).lowercase()
    "upperRoman" -> roman(number)
    "decimalZero" -> number.toString().padStart(2, '0')
    else -> number.toString()
}

private fun letters(number: Int): String = ('A' + (number - 1).mod(26)).toString().repeat((number - 1) / 26 + 1)

private val romans =
    listOf(
        1000 to "M", 900 to "CM", 500 to "D", 400 to "CD", 100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV",
        1 to "I"
    )

private fun roman(number: Int): String {
    var rest = number
    return buildString {
        romans.forEach { (value, sign) ->
            repeat(rest / value) { append(sign) }
            rest %= value
        }
    }
}
