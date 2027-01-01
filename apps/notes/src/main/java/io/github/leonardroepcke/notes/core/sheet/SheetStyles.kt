package io.github.leonardroepcke.notes.core.sheet

import io.github.leonardroepcke.notes.core.office.XmlDocument
import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.element
import io.github.leonardroepcke.notes.core.office.textNode

enum class Side { AUTO, LEFT, CENTER, RIGHT }

class CellStyle(val format: String, val bold: Boolean, val italic: Boolean, val fill: Int?, val ink: Int?, val side: Side, val wrap: Boolean)

private val plain = CellStyle("General", bold = false, italic = false, fill = null, ink = null, side = Side.AUTO, wrap = false)

class SheetStyles(val document: XmlDocument?, private val theme: List<Int>) {
    private val root = document?.root
    private val formats =
        root?.child("numFmts")?.all("numFmt").orEmpty().associate { (it.attr("numFmtId")?.toIntOrNull() ?: -1) to it.attr("formatCode").orEmpty() }
    private val fonts = root?.child("fonts")?.elements.orEmpty().toList()
    private val fills = root?.child("fills")?.elements.orEmpty().toList()
    private val cells = root?.child("cellXfs")?.elements.orEmpty().toList()
    private val styles = cells.map(::read)

    val count: Int get() = styles.size

    operator fun get(index: Int): CellStyle = styles.getOrNull(index) ?: plain

    private fun read(cell: XmlElement): CellStyle {
        val formatId = cell.attr("numFmtId")?.toIntOrNull() ?: 0
        val font = fonts.getOrNull(cell.attr("fontId")?.toIntOrNull() ?: 0)
        val pattern = fills.getOrNull(cell.attr("fillId")?.toIntOrNull() ?: 0)?.child("patternFill")
        val alignment = cell.child("alignment")
        val side = when (alignment?.attr("horizontal")) {
            "left" -> Side.LEFT
            "center", "centerContinuous" -> Side.CENTER
            "right" -> Side.RIGHT
            else -> Side.AUTO
        }
        return CellStyle(
            format = formats[formatId] ?: builtInFormat(formatId),
            bold = isOn(font?.child("b")),
            italic = isOn(font?.child("i")),
            fill = pattern?.takeIf { it.attr("patternType") == "solid" }?.child("fgColor")?.let(::color),
            ink = font?.child("color")?.let(::color),
            side = side,
            wrap = alignment?.attr("wrapText") in setOf("1", "true")
        )
    }

    private fun isOn(node: XmlElement?): Boolean = node != null && node.attr("val") !in setOf("0", "false")

    private fun color(node: XmlElement): Int? {
        node.attr("rgb")?.takeLast(6)?.toIntOrNull(16)?.let { return it }
        val base = node.attr("theme")?.toIntOrNull()?.let(theme::getOrNull) ?: return null
        return tinted(base, node.attr("tint")?.toDoubleOrNull() ?: 0.0)
    }

    fun withFormat(style: Int, formatId: Int): Pair<SheetStyles, Int> {
        val list = root?.child("cellXfs") ?: return this to style
        val source = document ?: return this to style
        val base = cells.getOrNull(style) ?: return this to style
        val wanted = base.withAttr("numFmtId", "$formatId").withAttr("applyNumberFormat", "1")
        val known = cells.indexOfFirst { it.toString() == wanted.toString() }
        if (known >= 0) return this to known
        val nextList = list.withChildren(list.children + wanted).withAttr("count", "${cells.size + 1}")
        val nextRoot = root.withChildren(root.children.map { if (it === list) nextList else it })
        return SheetStyles(source.withRoot(nextRoot), theme) to cells.size
    }

    companion object {
        fun themeColors(theme: XmlDocument?): List<Int> {
            val scheme = theme?.root?.child("themeElements")?.child("clrScheme") ?: return emptyList()
            val found = scheme.elements.map { entry ->
                val color = entry.elements.firstOrNull()
                (color?.attr("lastClr") ?: color?.attr("val"))?.toIntOrNull(16) ?: 0
            }.toList()
            return if (found.size < 4) found else listOf(found[1], found[0], found[3], found[2]) + found.drop(4)
        }
    }
}

private fun <T> Sequence<T>?.orEmpty(): Sequence<T> = this ?: emptySequence()

private fun tinted(color: Int, tint: Double): Int {
    val shade = { channel: Int -> (if (tint < 0) channel * (1 + tint) else channel + (255 - channel) * tint).toInt().coerceIn(0, 255) }
    return (shade(color shr 16 and 0xFF) shl 16) or (shade(color shr 8 and 0xFF) shl 8) or shade(color and 0xFF)
}

fun inlineText(owner: XmlElement, text: String): XmlElement = element(
    owner.sibling("is"),
    children = listOf(
        element(
            owner.sibling("t"),
            "xml:space" to "preserve",
            children = listOf(textNode(text))
        )
    )
)
