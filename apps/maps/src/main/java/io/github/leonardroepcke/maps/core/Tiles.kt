package io.github.leonardroepcke.maps.core

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.sinh
import kotlin.math.tan

const val MAX_TILES_PER_DOWNLOAD = 3000
private const val TOP_ZOOM = 14
private const val DETAIL_ZOOM = 10

data class Tile(val zoom: Int, val column: Int, val row: Int)

fun tileAt(point: LatLon, zoom: Int): Tile {
    val count = 1 shl zoom
    val column = ((point.lon + 180) / 360 * count).toInt()
    val row = ((1 - asinh(tan(Math.toRadians(point.lat))) / PI) / 2 * count).toInt()
    return Tile(zoom, column.coerceIn(0, count - 1), row.coerceIn(0, count - 1))
}

fun tileBox(tile: Tile): Box {
    val count = (1 shl tile.zoom).toDouble()
    fun lat(row: Int) = Math.toDegrees(atan(sinh(PI * (1 - 2 * row / count))))
    return Box(tile.column / count * 360 - 180, lat(tile.row + 1), (tile.column + 1) / count * 360 - 180, lat(tile.row))
}

private fun around(tile: Tile): List<Tile> {
    val limit = (1 shl tile.zoom) - 1
    return (-1..1).flatMap { right -> (-1..1).map { down -> Tile(tile.zoom, tile.column + right, tile.row + down) } }
        .filter { it.column in 0..limit && it.row in 0..limit }
}

private fun denser(points: List<LatLon>, step: Double): Sequence<LatLon> = sequence {
    points.firstOrNull()?.let { yield(it) }
    points.zipWithNext().forEach { (from, to) ->
        val parts = ceil(metersBetween(from, to) / step).toInt().coerceAtLeast(1)
        for (i in 1..parts) yield(between(from, to, i.toDouble() / parts))
    }
}

fun corridor(points: List<LatLon>, limit: Int = MAX_TILES_PER_DOWNLOAD): List<Tile> {
    val chosen = LinkedHashSet<Tile>()
    val dense = denser(points, 400.0).toList()
    for (zoom in 0..TOP_ZOOM) {
        val crossed = dense.mapTo(LinkedHashSet()) { tileAt(it, zoom) }
        val level = if (zoom < DETAIL_ZOOM) crossed else crossed.flatMapTo(LinkedHashSet(), ::around)
        if (chosen.size + level.size > limit) break
        chosen += level
    }
    return chosen.toList()
}

fun hilbertId(tile: Tile): Long {
    val before = ((1L shl (2 * tile.zoom)) - 1) / 3
    var column = tile.column
    var row = tile.row
    var distance = 0L
    var side = (1 shl tile.zoom) / 2
    while (side > 0) {
        val right = if (column and side > 0) 1 else 0
        val down = if (row and side > 0) 1 else 0
        distance += side.toLong() * side * ((3 * right) xor down)
        if (down == 0) {
            if (right == 1) {
                column = side - 1 - (column and (side - 1))
                row = side - 1 - (row and (side - 1))
            }
            column = row.also { row = column }
        }
        side /= 2
    }
    return before + distance
}
