package io.github.leonardroepcke.notes.core.sheet

import io.github.leonardroepcke.notes.core.office.XmlDocument
import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.XmlNode
import io.github.leonardroepcke.notes.core.office.element
import io.github.leonardroepcke.notes.core.office.textNode

private class SharedFormula(val formula: String, val origin: Spot)

class SheetLayout(val widths: Map<Int, Double>, val defaultWidth: Double, val heights: Map<Int, Double>, val merged: List<Area>, val frozen: Spot)

class Sheet private constructor(
    val name: String,
    val part: String,
    private val document: XmlDocument,
    private val base: Map<Spot, Cell>,
    private val changes: Map<Spot, Cell>,
    val locked: Set<Area>,
    val layout: SheetLayout,
    val bounds: Area
) {
    val cells: Sequence<Pair<Spot, Cell>>
        get() = base.asSequence().filter { it.key !in changes }.map { it.key to it.value } + changes.asSequence().map { it.key to it.value }
    val isChanged: Boolean get() = changes.isNotEmpty()

    val stale: Set<Spot> by lazy { changes.filterValues { it.stale }.keys }

    private val byColumn: Map<Int, IntArray> by lazy {
        cells.filter {
            it.second.value !is Value.Empty
        }.groupBy({ it.first.column }, { it.first.row }).mapValues { (_, rows) -> rows.toIntArray().apply { sort() } }
    }

    operator fun get(spot: Spot): Cell? = changes[spot] ?: base[spot]

    fun value(spot: Spot): Value = get(spot)?.value ?: Value.Empty

    fun filled(area: Area): List<Pair<Spot, Value>> {
        if (area.rows.toLong() * area.columns <= SMALL_AREA) {
            return (area.top..area.bottom).flatMap { row -> (area.left..area.right).map { Spot(row, it) } }.mapNotNull { spot -> filledAt(spot) }
        }
        return (area.left..minOf(area.right, bounds.right)).flatMap { column ->
            byColumn[column]?.asSequence().orEmpty().filter { it in area.top..area.bottom }.map { Spot(it, column) }.toList()
        }.sortedWith(compareBy({ it.row }, { it.column })).mapNotNull(::filledAt)
    }

    private fun filledAt(spot: Spot): Pair<Spot, Value>? = value(spot).takeIf { it !is Value.Empty }?.let { spot to it }

    fun with(updates: Map<Spot, Cell>): Sheet {
        val rows = maxOf(bounds.bottom, updates.keys.maxOfOrNull { it.row } ?: 0)
        val columns = maxOf(bounds.right, updates.keys.maxOfOrNull { it.column } ?: 0)
        return Sheet(name, part, document, base, changes + updates, locked, layout, Area(0, 0, rows, columns))
    }

    fun hasConditionalColors(): Boolean = document.root.child("conditionalFormatting") != null

    fun isLocked(spot: Spot): Boolean = locked.any { spot in it }

    fun anchor(spot: Spot): Spot = layout.merged.firstOrNull { spot in it }?.let { Spot(it.top, it.left) } ?: spot

    fun toDocument(): XmlDocument {
        if (changes.isEmpty()) return document
        val root = document.root
        val byRow = changes.entries.groupBy({ it.key.row }, { it.key.column to it.value }).toSortedMap()
        val children = root.children.map { child ->
            when {
                child !is XmlElement -> child
                child.local == "sheetData" -> child.withChildren(mergedRows(child, byRow))
                child.local == "dimension" -> child.withAttr("ref", "A1:${spotName(Spot(bounds.bottom, bounds.right))}")
                else -> child
            }
        }
        return document.withRoot(root.withChildren(children))
    }

    private fun mergedRows(data: XmlElement, changed: Map<Int, List<Pair<Int, Cell>>>): List<XmlNode> {
        val waiting = changed.toSortedMap()
        val next = mutableListOf<XmlNode>()
        var last = -1
        data.children.forEach { node ->
            if (node !is XmlElement) {
                next += node
                return@forEach
            }
            val row = node.attr("r")?.toIntOrNull()?.minus(1) ?: (last + 1)
            last = row
            while (waiting.isNotEmpty() &&
                waiting.firstKey() < row
            ) {
                next += newRow(data, waiting.firstKey(), waiting.remove(waiting.firstKey()).orEmpty())
            }
            val updates = waiting.remove(row)
            next += if (updates == null) node else mergedRow(node, row, updates)
        }
        waiting.forEach { (row, cells) -> next += newRow(data, row, cells) }
        return next
    }

    private fun newRow(data: XmlElement, row: Int, cells: List<Pair<Int, Cell>>): XmlElement =
        mergedRow(element(data.sibling("row"), "r" to "${row + 1}"), row, cells)

    private fun mergedRow(node: XmlElement, row: Int, cells: List<Pair<Int, Cell>>): XmlElement {
        val waiting = cells.toMap().toSortedMap()
        val next = mutableListOf<XmlElement>()
        var last = -1
        node.elements.forEach { cell ->
            val column = cell.attr("r")?.let(::parseSpot)?.column ?: (last + 1)
            last = column
            while (waiting.isNotEmpty() &&
                waiting.firstKey() < column
            ) {
                waiting.firstKey().let { at -> next += cellNode(node, null, Spot(row, at), waiting.remove(at)!!) }
            }
            val update = waiting.remove(column)
            next += if (update == null) cell else cellNode(node, cell, Spot(row, column), update)
        }
        waiting.forEach { (column, cell) -> next += cellNode(node, null, Spot(row, column), cell) }
        return node.withAttr("spans", null).withChildren(next)
    }

    companion object {
        private const val SMALL_AREA = 256

        fun read(name: String, part: String, document: XmlDocument, shared: List<String>, tableHeaders: List<Area>): Sheet {
            val reader = SheetReader(shared)
            val data = document.root.child("sheetData")
            val cells = data?.let(reader::cells).orEmpty()
            val merged = document.root.child("mergeCells")?.elements?.mapNotNull { it.attr("ref")?.let(::parseArea) }?.toList().orEmpty()
            val bottom = maxOf(cells.keys.maxOfOrNull { it.row } ?: 0, merged.maxOfOrNull { it.bottom } ?: 0)
            val right = maxOf(cells.keys.maxOfOrNull { it.column } ?: 0, merged.maxOfOrNull { it.right } ?: 0)
            val layout = readLayout(document.root, merged)
            return Sheet(name, part, document, cells, emptyMap(), (reader.arrays + tableHeaders).toSet(), layout, Area(0, 0, bottom, right))
        }
    }
}

private fun cellNode(row: XmlElement, old: XmlElement?, spot: Spot, cell: Cell): XmlElement {
    val base = old ?: element(row.sibling("c"), "r" to spotName(spot))
    val type = when (cell.value) {
        is Value.Text -> if (cell.formula != null) "str" else "inlineStr"
        is Value.Bool -> "b"
        is Value.Error -> "e"
        else -> null
    }
    val formula = cell.formula?.let { element(row.sibling("f"), children = listOf(textNode(it))) }
    val content = when (val value = cell.value) {
        Value.Empty -> null
        is Value.Number -> element(row.sibling("v"), children = listOf(textNode(numberText(value.number))))
        is Value.Bool -> element(row.sibling("v"), children = listOf(textNode(if (value.value) "1" else "0")))
        is Value.Error -> element(row.sibling("v"), children = listOf(textNode(value.code)))
        is Value.Text -> if (cell.formula == null) inlineText(row, value.text) else element(row.sibling("v"), children = listOf(textNode(value.text)))
    }
    val styled = base.withAttr("s", cell.style.takeIf { it != 0 }?.toString()).withAttr("t", type)
    return styled.withAttr("cm", null).withAttr("vm", null).withChildren(listOfNotNull(formula, content))
}

private fun readLayout(root: XmlElement, merged: List<Area>): SheetLayout {
    val widths = HashMap<Int, Double>()
    root.child("cols")?.elements.orEmpty().forEach { entry ->
        val first = entry.attr("min")?.toIntOrNull() ?: return@forEach
        val last = entry.attr("max")?.toIntOrNull() ?: first
        val width = if (entry.attr("hidden") in setOf("1", "true")) 0.0 else entry.attr("width")?.toDoubleOrNull() ?: return@forEach
        if (last - first < 1000) for (column in first..last) widths[column - 1] = width
    }
    val heights = HashMap<Int, Double>()
    root.child("sheetData")?.elements.orEmpty().forEachIndexed { i, row ->
        val at = row.attr("r")?.toIntOrNull()?.minus(1) ?: i
        if (row.attr("hidden") in setOf("1", "true")) heights[at] = 0.0 else row.attr("ht")?.toDoubleOrNull()?.let { heights[at] = it }
    }
    val settings = root.child("sheetFormatPr")
    val pane = root.child("sheetViews")?.child("sheetView")?.child("pane")?.takeIf { it.attr("state")?.startsWith("frozen") == true }
    val frozen = Spot(pane?.attr("ySplit")?.toDoubleOrNull()?.toInt() ?: 0, pane?.attr("xSplit")?.toDoubleOrNull()?.toInt() ?: 0)
    return SheetLayout(widths, settings?.attr("defaultColWidth")?.toDoubleOrNull() ?: 10.0, heights, merged, frozen)
}

private fun <T> Sequence<T>?.orEmpty(): Sequence<T> = this ?: emptySequence()

private class SheetReader(private val shared: List<String>) {
    val arrays = mutableListOf<Area>()
    private val sharedFormulas = HashMap<String, SharedFormula>()

    fun cells(data: XmlElement): Map<Spot, Cell> {
        val found = HashMap<Spot, Cell>()
        var row = -1
        data.elements.forEach { node ->
            row = node.attr("r")?.toIntOrNull()?.minus(1) ?: (row + 1)
            var column = -1
            node.elements.forEach { cell ->
                val attributes = cell.attributes().toMap()
                val spot = attributes["r"]?.let(::parseSpot) ?: Spot(row, column + 1)
                column = spot.column
                found[spot] = read(cell, attributes, spot)
            }
        }
        return found
    }

    private fun read(node: XmlElement, attributes: Map<String, String>, spot: Spot): Cell {
        val formula = node.child("f")?.let { formula(it, spot) }
        val raw = node.child("v")?.text
        val value = when (attributes["t"]) {
            "s" -> raw?.trim()?.toIntOrNull()?.let(shared::getOrNull)?.let(Value::Text) ?: Value.Empty
            "inlineStr" -> node.child("is")?.let { Value.Text(richText(it)) } ?: Value.Empty
            "str", "d" -> raw?.let(Value::Text) ?: Value.Empty
            "b" -> Value.Bool(raw?.trim() == "1" || raw?.trim() == "true")
            "e" -> Value.Error(raw.orEmpty())
            else -> raw?.trim()?.toDoubleOrNull()?.let(Value::Number) ?: Value.Empty
        }
        return Cell(value, formula, attributes["s"]?.toIntOrNull() ?: 0)
    }

    private fun formula(node: XmlElement, spot: Spot): String? {
        val text = node.text
        val kind = node.attr("t")
        if (kind == "array" || kind == "dataTable") arrays += node.attr("ref")?.let(::parseArea) ?: Area(spot.row, spot.column, spot.row, spot.column)
        if (kind != "shared") return text.takeIf { it.isNotEmpty() }
        val id = node.attr("si").orEmpty()
        if (text.isNotEmpty()) {
            sharedFormulas[id] = SharedFormula(text, spot)
            return text
        }
        val master = sharedFormulas[id] ?: return null
        return try {
            moveFormula(master.formula, spot.row - master.origin.row, spot.column - master.origin.column)
        } catch (_: UnsupportedFormula) {
            null
        }
    }
}

fun richText(node: XmlElement): String = node.elements.joinToString("") { part ->
    when (part.local) {
        "t" -> part.text
        "r" -> part.child("t")?.text.orEmpty()
        else -> ""
    }
}
