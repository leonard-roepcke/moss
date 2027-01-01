package io.github.leonardroepcke.notes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollable2DState
import androidx.compose.foundation.gestures.scrollable2D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossColors
import io.github.leonardroepcke.notes.core.sheet.Area
import io.github.leonardroepcke.notes.core.sheet.Cell
import io.github.leonardroepcke.notes.core.sheet.CellStyle
import io.github.leonardroepcke.notes.core.sheet.NumberPrinter
import io.github.leonardroepcke.notes.core.sheet.Sheet
import io.github.leonardroepcke.notes.core.sheet.Side
import io.github.leonardroepcke.notes.core.sheet.Spot
import io.github.leonardroepcke.notes.core.sheet.Value
import io.github.leonardroepcke.notes.core.sheet.Workbook
import io.github.leonardroepcke.notes.core.sheet.columnName
import io.github.leonardroepcke.notes.core.sheet.shownFormula
import io.github.leonardroepcke.notes.core.sheet.spotName
import java.util.Locale

private const val SPARE_ROWS = 40
private const val SPARE_COLUMNS = 6
private const val FEWEST_COLUMNS = 12
private const val MAX_OVERFLOW = 6

class Axis(sizes: FloatArray, val frozen: Int) {
    private val starts = FloatArray(sizes.size + 1).also { all -> sizes.forEachIndexed { i, size -> all[i + 1] = all[i] + size } }
    val count: Int = sizes.size
    val total: Float get() = starts.last()
    val frozenSize: Float get() = starts[frozen]

    fun start(index: Int): Float = starts[index]

    fun size(index: Int): Float = starts[index + 1] - starts[index]

    fun at(position: Float): Int = starts.binarySearch(position).let { if (it >= 0) it else -it - 2 }.coerceIn(0, count - 1)
}

private fun columnAxis(sheet: Sheet, density: Density): Axis = with(density) {
    val count = maxOf(sheet.bounds.right + 1 + SPARE_COLUMNS, FEWEST_COLUMNS)
    val sizes =
        FloatArray(count) { column ->
            (sheet.layout.widths[column] ?: sheet.layout.defaultWidth).let { if (it == 0.0) 0f else (it * 7.4 + 10).dp.toPx() }
        }
    Axis(sizes, sheet.layout.frozen.column.coerceAtMost(3))
}

private fun rowAxis(sheet: Sheet, density: Density): Axis = with(density) {
    val sizes =
        FloatArray(sheet.bounds.bottom + 1 + SPARE_ROWS) { row ->
            (sheet.layout.heights[row]?.let { if (it == 0.0) 0.0 else maxOf(it * 1.6, 30.0) } ?: 30.0).dp.toPx()
        }
    Axis(sizes, sheet.layout.frozen.row.coerceAtMost(6))
}

class GridFrame(val rows: Axis, val columns: Axis, val scroll: Offset, val head: Size) {
    fun left(column: Int): Float = head.width + columns.start(column) - if (column < columns.frozen) 0f else scroll.x

    fun top(row: Int): Float = head.height + rows.start(row) - if (row < rows.frozen) 0f else scroll.y

    fun spotAt(tap: Offset): Spot? {
        if (tap.x < head.width || tap.y < head.height) return null
        val inside = Offset(tap.x - head.width, tap.y - head.height)
        val column = columns.at(if (inside.x < columns.frozenSize) inside.x else inside.x + scroll.x)
        val row = rows.at(if (inside.y < rows.frozenSize) inside.y else inside.y + scroll.y)
        return Spot(row, column)
    }

    fun area(area: Area): Rect = Rect(
        left(area.left),
        top(area.top),
        left(area.left) + columns.start(minOf(area.right + 1, columns.count)) - columns.start(area.left),
        top(area.top) + rows.start(minOf(area.bottom + 1, rows.count)) - rows.start(area.top)
    )
}

@Composable
fun SheetGrid(book: Workbook, index: Int, chosen: Spot, typed: String?, modifier: Modifier, onTap: (Spot) -> Unit) {
    val density = LocalDensity.current
    val sheet = book.sheets[index]
    val columns = remember(sheet.layout, sheet.bounds.right, density) { columnAxis(sheet, density) }
    val rows = remember(sheet.layout, sheet.bounds.bottom, density) { rowAxis(sheet, density) }
    val head = with(density) { Size((if (rows.count > 9999) 60.dp else 40.dp).toPx(), 26.dp.toPx()) }
    var view by remember { mutableStateOf(IntSize.Zero) }
    var scroll by remember(index) { mutableStateOf(Offset.Zero) }
    val limit = Offset((columns.total + head.width - view.width).coerceAtLeast(0f), (rows.total + head.height - view.height).coerceAtLeast(0f))
    val scroller = rememberScrollable2DState { delta ->
        val next = Offset((scroll.x - delta.x).coerceIn(0f, limit.x), (scroll.y - delta.y).coerceIn(0f, limit.y))
        val used = scroll - next
        scroll = next
        used
    }
    val frame = GridFrame(rows, columns, scroll, head)
    val current by rememberUpdatedState(frame)
    val tap by rememberUpdatedState(onTap)
    LaunchedEffect(chosen, view) {
        if (view != IntSize.Zero && chosen.row < rows.count && chosen.column < columns.count) scroll = reveal(frame, chosen, view, limit)
    }
    val painter = rememberPainter(book, sheet, typed?.let { chosen to it })
    val palette = Moss.colors
    Canvas(
        modifier.clipToBounds().testTag("grid").semantics { contentDescription = spotName(chosen) }.onSizeChanged { view = it }.scrollable2D(scroller)
            .pointerInput(Unit) { detectTapGestures { position -> current.spotAt(position)?.let { tap(it) } } }
    ) {
        drawRect(palette.surface)
        painter.draw(this, frame)
        val mark = frame.area(sheet.layout.merged.firstOrNull { chosen in it } ?: Area(chosen.row, chosen.column, chosen.row, chosen.column))
        clipRect(head.width, head.height) { drawRect(palette.accent, mark.topLeft, mark.size, style = Stroke(2.dp.toPx())) }
        painter.drawHeads(this, frame, chosen)
    }
}

private fun reveal(frame: GridFrame, spot: Spot, view: IntSize, limit: Offset): Offset {
    val cell = frame.area(Area(spot.row, spot.column, spot.row, spot.column))
    val left = frame.head.width + frame.columns.frozenSize
    val top = frame.head.height + frame.rows.frozenSize
    val dx = if (spot.column <
        frame.columns.frozen
    ) {
        0f
    } else if (cell.left < left) {
        cell.left - left
    } else {
        (cell.right - view.width).coerceIn(0f, (cell.left - left).coerceAtLeast(0f))
    }
    val dy = if (spot.row <
        frame.rows.frozen
    ) {
        0f
    } else if (cell.top < top) {
        cell.top - top
    } else {
        (cell.bottom - view.height).coerceIn(0f, (cell.top - top).coerceAtLeast(0f))
    }
    return Offset((frame.scroll.x + dx).coerceIn(0f, limit.x), (frame.scroll.y + dy).coerceIn(0f, limit.y))
}

@Composable
private fun rememberPainter(book: Workbook, sheet: Sheet, typed: Pair<Spot, String>?): GridPainter {
    val measurer = rememberTextMeasurer(cacheSize = 600)
    val palette = Moss.colors
    val style = Moss.type.bodyMedium
    val label = Moss.type.labelMedium
    val printer = remember(book.date1904) { NumberPrinter(Locale.getDefault(), book.date1904) }
    return remember(book, sheet, palette, typed) { GridPainter(book, sheet, typed, palette, measurer, style, label, printer) }
}

private class GridPainter(
    private val book: Workbook,
    private val sheet: Sheet,
    private val typed: Pair<Spot, String>?,
    private val palette: MossColors,
    private val measurer: TextMeasurer,
    private val text: TextStyle,
    private val label: TextStyle,
    private val printer: NumberPrinter
) {
    fun draw(scope: DrawScope, frame: GridFrame) = with(scope) {
        val split = Offset(frame.head.width + frame.columns.frozenSize, frame.head.height + frame.rows.frozenSize)
        val freeRows =
            frame.rows.at(frame.scroll.y + frame.rows.frozenSize).coerceAtLeast(frame.rows.frozen)..frame.rows.at(
                frame.scroll.y + size.height - frame.head.height
            )
        val freeColumns =
            frame.columns.at(frame.scroll.x + frame.columns.frozenSize).coerceAtLeast(frame.columns.frozen)..frame.columns.at(
                frame.scroll.x + size.width - frame.head.width
            )
        val stuckRows = 0 until frame.rows.frozen
        val stuckColumns = 0 until frame.columns.frozen
        clipRect(split.x, split.y) { region(this, frame, freeRows, freeColumns) }
        clipRect(split.x, frame.head.height, size.width, split.y) { region(this, frame, stuckRows, freeColumns) }
        clipRect(frame.head.width, split.y, split.x, size.height) { region(this, frame, freeRows, stuckColumns) }
        clipRect(frame.head.width, frame.head.height, split.x, split.y) { region(this, frame, stuckRows, stuckColumns) }
        if (frame.rows.frozen > 0) drawLine(palette.lineStrong, Offset(0f, split.y), Offset(size.width, split.y), 1.dp.toPx())
        if (frame.columns.frozen > 0) drawLine(palette.lineStrong, Offset(split.x, 0f), Offset(split.x, size.height), 1.dp.toPx())
    }

    private fun region(scope: DrawScope, frame: GridFrame, rows: IntRange, columns: IntRange) {
        if (rows.isEmpty() || columns.isEmpty()) return
        val merged =
            sheet.layout.merged.filter { it.top <= rows.last && it.bottom >= rows.first && it.left <= columns.last && it.right >= columns.first }
        val covered = { spot: Spot -> merged.any { spot in it } }
        val line = with(scope) { 1.dp.toPx() } / 2
        val spots = rows.flatMap { row -> columns.map { Spot(row, it) } }.filterNot(covered)
        spots.forEach { background(scope, it, frame, Area(it.row, it.column, it.row, it.column), line) }
        merged.forEach { background(scope, Spot(it.top, it.left), frame, it, line) }
        val firstText = (columns.first - MAX_OVERFLOW).coerceAtLeast(0)
        val texts = rows.flatMap { row -> (firstText..columns.last).map { Spot(row, it) } }.filterNot(covered)
        texts.forEach { content(scope, it, frame, Area(it.row, it.column, it.row, it.column)) }
        merged.forEach { content(scope, Spot(it.top, it.left), frame, it) }
    }

    private fun background(scope: DrawScope, spot: Spot, frame: GridFrame, area: Area, line: Float) {
        val place = frame.area(area)
        val fill = sheet[spot]?.let { book.styles[it.style].fill }
        if (fill != null) scope.drawRect(Color(0xFF000000 or fill.toLong()), place.topLeft, place.size)
        scope.drawRect(palette.line, place.topLeft, place.size, style = Stroke(line))
    }

    private fun content(scope: DrawScope, spot: Spot, frame: GridFrame, area: Area) {
        val cell = sheet[spot]
        val written = typed?.takeIf { it.first == spot }?.second
        val shown = written ?: cell?.let(::shown).orEmpty()
        if (shown.isEmpty()) return
        val style = book.styles[cell?.style ?: 0]
        val place = frame.area(area)
        val padding = with(scope) { 6.dp.toPx() }
        val number = written == null && cell?.value is Value.Number
        val room = place.width + if (number || style.wrap || area.columns > 1) 0f else overflow(spot, frame)
        val width = (room - padding * 2).toInt()
        if (width <= 0) return
        val look = look(style, cell)
        val fits =
            measurer.measure(
                shown,
                look,
                TextOverflow.Clip,
                softWrap = style.wrap,
                constraints = Constraints(maxWidth = if (number) Constraints.Infinity else width)
            )
        val result = if (number && fits.size.width > width) measurer.measure(hashes(width, fits.size.width / shown.length), look) else fits
        val left = when (if (written != null) Side.LEFT else side(style, cell)) {
            Side.RIGHT -> place.left + room - padding - result.size.width
            Side.CENTER -> place.left + (room - result.size.width) / 2
            else -> place.left + padding
        }
        with(scope) {
            clipRect(place.left, place.top, place.left + room, place.bottom) {
                drawText(result, topLeft = Offset(left, place.top + ((place.height - result.size.height) / 2).coerceAtLeast(0f)))
            }
        }
    }

    private fun look(style: CellStyle, cell: Cell?): TextStyle = text.copy(
        color = ink(style, cell),
        fontWeight = if (style.bold) FontWeight.Bold else text.fontWeight,
        fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal
    )

    private fun hashes(width: Int, each: Int): String = "#".repeat((width / each.coerceAtLeast(1)).coerceAtLeast(1))

    private fun shown(cell: Cell): String {
        if (cell.value is Value.Empty) return cell.formula?.let(::shownFormula).orEmpty()
        return printer.show(cell.value, book.styles[cell.style].format)
    }

    private fun overflow(spot: Spot, frame: GridFrame): Float {
        val next = (spot.column + 1..minOf(spot.column + MAX_OVERFLOW, frame.columns.count - 1)).takeWhile { column ->
            sheet.value(Spot(spot.row, column)) is Value.Empty && (typed?.first != Spot(spot.row, column))
        }
        return next.sumOf { frame.columns.size(it).toDouble() }.toFloat()
    }

    private fun side(style: CellStyle, cell: Cell?): Side = when {
        style.side != Side.AUTO -> style.side
        cell?.value is Value.Number -> Side.RIGHT
        cell?.value is Value.Bool || cell?.value is Value.Error -> Side.CENTER
        else -> Side.LEFT
    }

    private fun ink(style: CellStyle, cell: Cell?): Color {
        val fill = style.fill?.let { Color(0xFF000000 or it.toLong()) }
        if (fill != null) return if (fill.luminance() > 0.4f == palette.surface.luminance() > 0.4f) palette.ink else palette.surface
        return if (cell?.stale == true) {
            palette.warning
        } else if (cell?.value is Value.Error) {
            palette.danger
        } else {
            palette.ink
        }
    }

    fun drawHeads(scope: DrawScope, frame: GridFrame, chosen: Spot) = with(scope) {
        val head = frame.head
        drawRect(palette.surfaceMuted, Offset.Zero, Size(size.width, head.height))
        drawRect(palette.surfaceMuted, Offset.Zero, Size(head.width, size.height))
        val firstColumn = frame.columns.at(frame.scroll.x + frame.columns.frozenSize)
        val lastColumn = frame.columns.at(frame.scroll.x + size.width - head.width)
        val firstRow = frame.rows.at(frame.scroll.y + frame.rows.frozenSize)
        val lastRow = frame.rows.at(frame.scroll.y + size.height - head.height)
        val columnHead = { column: Int ->
            headText(columnName(column), Rect(Offset(frame.left(column), 0f), Size(frame.columns.size(column), head.height)), column == chosen.column)
        }
        val rowHead = { row: Int ->
            headText("${row + 1}", Rect(Offset(0f, frame.top(row)), Size(head.width, frame.rows.size(row))), row == chosen.row)
        }
        clipRect(head.width + frame.columns.frozenSize, 0f, size.width, head.height) {
            for (column in maxOf(firstColumn, frame.columns.frozen)..lastColumn) columnHead(column)
        }
        for (column in 0 until frame.columns.frozen) columnHead(column)
        clipRect(0f, head.height + frame.rows.frozenSize, head.width, size.height) {
            for (row in maxOf(firstRow, frame.rows.frozen)..lastRow) rowHead(row)
        }
        for (row in 0 until frame.rows.frozen) rowHead(row)
        drawRect(palette.surfaceMuted, Offset.Zero, head)
        drawLine(palette.line, Offset(0f, head.height), Offset(size.width, head.height))
        drawLine(palette.line, Offset(head.width, 0f), Offset(head.width, size.height))
    }

    private fun DrawScope.headText(name: String, place: Rect, chosen: Boolean) {
        if (place.width <= 0f || place.height <= 0f) return
        val result = measurer.measure(name, label.copy(color = if (chosen) palette.accent else palette.muted))
        drawText(result, topLeft = Offset(place.center.x - result.size.width / 2f, place.center.y - result.size.height / 2f))
    }
}
