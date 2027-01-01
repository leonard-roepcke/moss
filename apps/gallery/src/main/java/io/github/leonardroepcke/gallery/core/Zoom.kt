package io.github.leonardroepcke.gallery.core

import kotlin.math.ceil
import kotlin.math.floor

const val TILE = 512

data class Zoom(val scale: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)

data class Tile(val sample: Int, val column: Int, val row: Int)

data class Region(val left: Int, val top: Int, val right: Int, val bottom: Int)

fun fit(width: Float, height: Float, viewWidth: Float, viewHeight: Float): Box {
    if (width <= 0f || height <= 0f) return Box(0f, 0f, viewWidth, viewHeight)
    val scale = minOf(viewWidth / width, viewHeight / height)
    return Box((viewWidth - width * scale) / 2, (viewHeight - height * scale) / 2, width * scale, height * scale)
}

fun cover(cell: Box, width: Float, height: Float): Box {
    if (width <= 0f || height <= 0f) return cell
    val scale = maxOf(cell.width / width, cell.height / height)
    return Box(cell.left + (cell.width - width * scale) / 2, cell.top + (cell.height - height * scale) / 2, width * scale, height * scale)
}

fun between(from: Box, to: Box, part: Float): Box = Box(
    from.left + (to.left - from.left) * part,
    from.top + (to.top - from.top) * part,
    from.width + (to.width - from.width) * part,
    from.height + (to.height - from.height) * part,
)

fun centreSquare(box: Box): Box {
    val side = minOf(box.width, box.height)
    return Box(box.left + (box.width - side) / 2, box.top + (box.height - side) / 2, side, side)
}

fun zoomed(fitted: Box, zoom: Zoom, viewWidth: Float, viewHeight: Float): Box {
    val centreX = viewWidth / 2
    val centreY = viewHeight / 2
    return Box(
        (fitted.left - centreX) * zoom.scale + centreX + zoom.panX,
        (fitted.top - centreY) * zoom.scale + centreY + zoom.panY,
        fitted.width * zoom.scale,
        fitted.height * zoom.scale,
    )
}

fun Zoom.kept(fitted: Box, viewWidth: Float, viewHeight: Float): Zoom {
    val roomX = maxOf((fitted.width * scale - viewWidth) / 2, 0f)
    val roomY = maxOf((fitted.height * scale - viewHeight) / 2, 0f)
    return copy(panX = panX.coerceIn(-roomX, roomX), panY = panY.coerceIn(-roomY, roomY))
}

fun Zoom.around(focalX: Float, focalY: Float, target: Float, viewWidth: Float, viewHeight: Float): Zoom {
    val change = target / scale
    val fromX = focalX - viewWidth / 2
    val fromY = focalY - viewHeight / 2
    return Zoom(target, fromX - (fromX - panX) * change, fromY - (fromY - panY) * change)
}

fun sampleFor(pixelsPerScreenPixel: Float): Int {
    var sample = 1
    while (sample * 2 <= pixelsPerScreenPixel) sample *= 2
    return sample
}

fun tilesFor(imageWidth: Int, imageHeight: Int, shown: Box, viewWidth: Float, viewHeight: Float): List<Tile> {
    val perPixel = imageWidth / shown.width
    val sample = sampleFor(perPixel)
    val step = TILE * sample
    val columns = span(-shown.left * perPixel, (viewWidth - shown.left) * perPixel, imageWidth, step)
    val rows = span(-shown.top * perPixel, (viewHeight - shown.top) * perPixel, imageHeight, step)
    return rows.flatMap { row -> columns.map { column -> Tile(sample, column, row) } }
}

private fun span(from: Float, until: Float, size: Int, step: Int): IntRange {
    val first = floor(from.coerceIn(0f, size.toFloat()) / step).toInt()
    val last = ceil(until.coerceIn(0f, size.toFloat()) / step).toInt()
    return first until last
}

fun Tile.region(imageWidth: Int, imageHeight: Int): Region {
    val step = TILE * sample
    return Region(column * step, row * step, minOf((column + 1) * step, imageWidth), minOf((row + 1) * step, imageHeight))
}

fun Region.stored(turn: Int, imageWidth: Int, imageHeight: Int): Region = when (turn) {
    90 -> Region(top, imageWidth - right, bottom, imageWidth - left)
    180 -> Region(imageWidth - right, imageHeight - bottom, imageWidth - left, imageHeight - top)
    270 -> Region(imageHeight - bottom, left, imageHeight - top, right)
    else -> this
}
