package io.github.leonardroepcke.gallery.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

data class Density(val columns: Int, val grouping: Grouping)

val densities = listOf(
    Density(3, Grouping.DAY),
    Density(4, Grouping.DAY),
    Density(6, Grouping.MONTH),
    Density(9, Grouping.MONTH),
    Density(14, Grouping.MONTH),
    Density(21, Grouping.YEAR),
    Density(30, Grouping.YEAR),
)

const val START_DENSITY = 1

fun columnsFor(density: Density, width: Int, height: Int): Int =
    if (width <= height || height <= 0) density.columns else (density.columns * width / height.toFloat()).roundToInt()

data class Blend(val near: Int, val far: Int, val part: Float)

data class Anchor(val index: Int, val partX: Float, val partY: Float)

data class Placement(val scale: Float, val left: Float, val top: Float)

fun blend(cells: List<Float>, cell: Float): Blend {
    if (cell >= cells.first()) return Blend(0, 0, 0f)
    if (cell <= cells.last()) return Blend(cells.lastIndex, cells.lastIndex, 0f)
    val far = cells.indexOfFirst { it <= cell }
    val near = far - 1
    return Blend(near, far, ln(cells[near] / cell) / ln(cells[near] / cells[far]))
}

fun settle(cells: List<Float>, start: Int, cell: Float): Int {
    val nearest = cells.indices.minBy { abs(ln(cell / cells[it])) }
    if (nearest != start) return nearest
    val change = cell / cells[start]
    return when {
        change > 1.12f -> maxOf(start - 1, 0)
        change < 0.89f -> minOf(start + 1, cells.lastIndex)
        else -> start
    }
}

fun anchorAt(grid: GridGeometry, left: Float, top: Float): Anchor? {
    val index = grid.nearest(left, top)
    if (index < 0) return null
    return Anchor(index, (left - grid.left(index)) / grid.cell, (top - grid.top(index)) / grid.cell)
}

fun scrollFor(grid: GridGeometry, anchor: Anchor, focalY: Float, viewHeight: Float): Float =
    (grid.top(anchor.index) + anchor.partY * grid.cell - focalY).coerceIn(0f, maxOf(grid.height - viewHeight, 0f))

fun place(
    grid: GridGeometry,
    anchor: Anchor,
    focalX: Float,
    focalY: Float,
    cell: Float,
    closeness: Float,
    viewHeight: Float,
): Placement {
    val scale = cell / grid.cell
    val left = focalX - (grid.left(anchor.index) + anchor.partX * grid.cell) * scale
    val top = focalY - (grid.top(anchor.index) + anchor.partY * grid.cell) * scale
    val settledTop = -scrollFor(grid, anchor, focalY, viewHeight)
    return Placement(scale, left * (1 - closeness), top + (settledTop - top) * closeness)
}
