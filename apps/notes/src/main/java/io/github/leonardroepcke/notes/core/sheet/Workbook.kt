package io.github.leonardroepcke.notes.core.sheet

import io.github.leonardroepcke.notes.core.office.OfficePackage
import io.github.leonardroepcke.notes.core.office.XmlDocument
import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.element
import java.io.IOException
import java.util.Locale

enum class SheetLimit { CHARTS, PICTURES, COMMENTS, CONDITIONAL_COLORS, PIVOT_TABLES, SIGNATURE, MACROS }

enum class Refusal { LOCKED, FORMULA }

class Workbook private constructor(
    private val source: OfficePackage,
    private val mainPart: String,
    private val document: XmlDocument,
    val sheets: List<Sheet>,
    val styles: SheetStyles,
    private val formulas: Lazy<FormulaGraph>,
    private val formulasChanged: Boolean = false
) {
    val date1904: Boolean = document.root.child("workbookPr")?.attr("date1904") in setOf("1", "true")
    val activeSheet: Int = (document.root.child("bookViews")?.child("workbookView")?.attr("activeTab")?.toIntOrNull() ?: 0).coerceIn(sheets.indices)
    val staleCount: Int get() = sheets.sumOf { it.stale.size }

    fun withMissingValues(): Workbook {
        if (sheets.none { sheet -> sheet.cells.any { (_, cell) -> cell.formula != null && cell.value is Value.Empty } }) return this
        val calculated = formulas.value.recalculate(sheets, formulas.value.withoutValue(sheets))
        return Workbook(source, mainPart, document, calculated, styles, formulas)
    }

    fun prepare() {
        formulas.value.prepare()
    }

    fun refusal(address: Address, text: String): Refusal? = when {
        sheets[address.sheet].isLocked(address.spot) -> Refusal.LOCKED
        isFormula(text) && !canParse(normalizeTyped(text.trim().drop(1))) -> Refusal.FORMULA
        else -> null
    }

    private fun isFormula(text: String): Boolean = text.trimStart().startsWith("=") && text.trim().length > 1

    private fun canParse(formula: String): Boolean = try {
        parseFormula(formula)
        true
    } catch (_: UnsupportedFormula) {
        false
    }

    fun type(address: Address, text: String, locale: Locale): Workbook {
        if (refusal(address, text) != null) return this
        val old = sheets[address.sheet][address.spot]
        if (isFormula(text)) return withCell(address, Cell(Value.Empty, normalizeTyped(text.trim().drop(1)), old?.style ?: 0), styles)
        val typed = readTyped(text, locale)
        val format = styles[old?.style ?: 0].format
        if (format == "@") return withCell(address, Cell(if (text.isEmpty()) Value.Empty else Value.Text(text), null, old?.style ?: 0), styles)
        val fits =
            typed.formatId == null || (typed.formatId == DATE_FORMAT && isDateFormat(format)) || (typed.formatId != DATE_FORMAT && '%' in format)
        val (nextStyles, style) = if (fits) styles to (old?.style ?: 0) else styles.withFormat(old?.style ?: 0, typed.formatId)
        return withCell(address, Cell(stored(typed), null, style), nextStyles)
    }

    private fun stored(typed: Typed): Value {
        val value = typed.value
        return if (date1904 && typed.formatId == DATE_FORMAT && value is Value.Number) Value.Number(value.number - 1462) else value
    }

    private fun withCell(address: Address, cell: Cell, nextStyles: SheetStyles): Workbook {
        val oldFormula = sheets[address.sheet][address.spot]?.formula
        val next = sheets.mapIndexed { i, sheet -> if (i == address.sheet) sheet.with(mapOf(address.spot to cell)) else sheet }
        val changedFormula = oldFormula != cell.formula
        val graph = if (changedFormula) formulas.value.with(address, cell.formula, sheets.map { it.name }) else formulas.value
        val calculated = graph.recalculate(next, listOf(address))
        return Workbook(source, mainPart, document, calculated, nextStyles, lazyOf(graph), formulasChanged || changedFormula)
    }

    fun toPackage(): OfficePackage {
        val withSheets = sheets.filter { it.isChanged }.fold(source) { files, sheet -> files.with(sheet.part, sheet.toDocument()) }
        val stylePart = source.relations(mainPart).values.firstOrNull { it.type == "styles" }?.target
        val changedStyles = styles.document
        val withStyles = if (stylePart != null && changedStyles != null) withSheets.with(stylePart, changedStyles) else withSheets
        val chain = source.relations(mainPart).values.firstOrNull { it.type == "calcChain" }?.target
        val withoutChain = if (formulasChanged && chain != null) withStyles.withoutPart(mainPart, chain) else withStyles
        return if (sheets.any { it.isChanged }) withoutChain.with(mainPart, document.withRoot(recalculatedOnLoad(document.root))) else withoutChain
    }

    fun limits(): Set<SheetLimit> = buildSet {
        val names = source.names
        if (names.any { it.contains("/charts/chart") }) add(SheetLimit.CHARTS)
        if (names.any { it.contains("/media/") }) add(SheetLimit.PICTURES)
        if (names.any { Regex(".*/(threadedC|c)omments?[^/]*(/[^/]*)?\\.xml").matches(it) }) add(SheetLimit.COMMENTS)
        if (names.any { it.contains("/pivotTables/") }) add(SheetLimit.PIVOT_TABLES)
        if (names.any { it.startsWith("_xmlsignatures/") }) add(SheetLimit.SIGNATURE)
        if (names.any { it.endsWith("vbaProject.bin") }) add(SheetLimit.MACROS)
        if (sheets.any { it.hasConditionalColors() }) add(SheetLimit.CONDITIONAL_COLORS)
    }

    companion object {
        fun open(source: OfficePackage): Workbook {
            val mainPart = source.mainPart("xl/workbook.xml")
            val document = source.xml(mainPart) ?: throw IOException("This is not an Excel file")
            val relations = source.relations(mainPart)
            val part = { type: String -> relations.values.firstOrNull { it.type == type }?.target?.let(source::xml) }
            val shared = part("sharedStrings")?.root?.all("si")?.map(::richText)?.toList().orEmpty()
            val sheets = document.root.child("sheets")?.elements.orEmpty().mapNotNull { entry ->
                val relation = relations[entry.attr("r:id") ?: entry.attr("id").orEmpty()]?.takeIf { it.type == "worksheet" }
                relation?.let { readSheet(source, entry.attr("name").orEmpty(), it.target, shared) }
            }.toList()
            if (sheets.isEmpty()) throw IOException("The file has no sheets")
            val styles = SheetStyles(part("styles"), SheetStyles.themeColors(part("theme")))
            return Workbook(source, mainPart, document, sheets, styles, lazy { FormulaGraph.of(sheets) })
        }

        private fun readSheet(source: OfficePackage, name: String, part: String, shared: List<String>): Sheet? {
            val document = source.xml(part) ?: return null
            val tables = source.relations(part).values.filter { it.type == "table" }.mapNotNull { source.xml(it.target)?.root }
            val headers =
                tables.filter { it.attr("headerRowCount") != "0" }.mapNotNull { it.attr("ref")?.let(::parseArea) }.map { it.copy(bottom = it.top) }
            return Sheet.read(name, part, document, shared, headers)
        }
    }
}

private fun <T> Sequence<T>?.orEmpty(): Sequence<T> = this ?: emptySequence()

private val afterCalculation =
    setOf(
        "oleSize", "customWorkbookViews", "pivotCaches", "smartTagPr", "smartTagTypes", "webPublishing",
        "fileRecoveryPr", "webPublishObjects", "extLst"
    )

private fun recalculatedOnLoad(root: XmlElement): XmlElement {
    val existing = root.child("calcPr")
    if (existing != null) return root.withChildren(root.children.map { if (it === existing) existing.withAttr("fullCalcOnLoad", "1") else it })
    val at = root.children.indexOfFirst { it is XmlElement && it.local in afterCalculation }.let { if (it < 0) root.children.size else it }
    return root.withChildren(root.children.take(at) + element(root.sibling("calcPr"), "fullCalcOnLoad" to "1") + root.children.drop(at))
}
