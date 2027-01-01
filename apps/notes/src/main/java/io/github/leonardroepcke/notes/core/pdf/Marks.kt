package io.github.leonardroepcke.notes.core.pdf

import kotlin.math.hypot

data class Point(val across: Float, val up: Float)

enum class Pen { INK, HIGHLIGHT }

sealed interface PdfMark {
    val id: String
    val page: Int
}

data class Stroke(override val id: String, override val page: Int, val points: List<Point>, val color: Int, val width: Float, val pen: Pen) : PdfMark

data class Remark(override val id: String, override val page: Int, val at: Point, val text: String, val color: Int, val size: Float = REMARK_SIZE) :
    PdfMark

const val REMARK_SIZE = 12f
const val REMARK_LINE = 1.25f

data class PdfPage(val index: Int, val turn: Int = 0)

enum class FieldKind { TEXT, CHECK, CHOICE }

data class Frame(val left: Float, val bottom: Float, val width: Float, val height: Float, val rotation: Int) {
    val shownWidth: Float get() = if (rotation % 180 == 0) width else height
    val shownHeight: Float get() = if (rotation % 180 == 0) height else width

    fun turned(turn: Int): Frame = copy(rotation = (rotation + turn).mod(360))

    fun toView(point: Point): Point {
        val across = (point.across - left) / width
        val down = 1 - (point.up - bottom) / height
        return when (rotation) {
            90 -> Point(1 - down, across)
            180 -> Point(1 - across, 1 - down)
            270 -> Point(down, 1 - across)
            else -> Point(across, down)
        }
    }

    fun toPage(view: Point): Point {
        val (across, down) = when (rotation) {
            90 -> Point(view.up, 1 - view.across)
            180 -> Point(1 - view.across, 1 - view.up)
            270 -> Point(1 - view.up, view.across)
            else -> view
        }
        return Point(left + across * width, bottom + (1 - down) * height)
    }
}

data class Box(val left: Float, val bottom: Float, val right: Float, val top: Float) {
    operator fun contains(point: Point): Boolean = point.across in left..right && point.up in bottom..top

    fun grown(by: Float) = Box(left - by, bottom - by, right + by, top + by)
}

data class FormField(
    val name: String,
    val page: Int,
    val box: Box,
    val kind: FieldKind,
    val value: String,
    val options: List<String>,
    val multiline: Boolean,
    val onValue: String = ""
)

data class PdfEdits(val pages: List<PdfPage>, val marks: List<PdfMark> = emptyList(), val fields: Map<String, String> = emptyMap()) {
    fun with(mark: PdfMark): PdfEdits = copy(marks = marks.filterNot { it.id == mark.id } + mark)

    fun without(id: String): PdfEdits = copy(marks = marks.filterNot { it.id == id })

    fun turned(index: Int): PdfEdits = copy(pages = pages.map { if (it.index == index) it.copy(turn = (it.turn + 90) % 360) else it })

    fun withoutPage(index: Int): PdfEdits = if (pages.size <
        2
    ) {
        this
    } else {
        copy(pages = pages.filterNot { it.index == index }, marks = marks.filterNot { it.page == index })
    }

    fun withField(name: String, value: String): PdfEdits = copy(fields = fields + (name to value))
}

fun boundsOf(points: List<Point>): Box = Box(points.minOf { it.across }, points.minOf { it.up }, points.maxOf { it.across }, points.maxOf { it.up })

fun remarkBox(remark: Remark, rotation: Int, textWidth: Float): Box {
    val height = remark.text.lines().size * remark.size * REMARK_LINE
    val (across, up) = when (rotation) {
        90 -> Point(height, textWidth)
        180 -> Point(-textWidth, height)
        270 -> Point(-height, -textWidth)
        else -> Point(textWidth, -height)
    }
    val (x, y) = remark.at
    return Box(minOf(x, x + across), minOf(y, y + up), maxOf(x, x + across), maxOf(y, y + up))
}

fun touches(stroke: Stroke, point: Point, reach: Float): Boolean {
    val limit = reach + stroke.width / 2
    if (point !in boundsOf(stroke.points).grown(limit)) return false
    if (stroke.points.size == 1) return distance(point, stroke.points[0], stroke.points[0]) <= limit
    return stroke.points.zipWithNext().any { (first, second) -> distance(point, first, second) <= limit }
}

private fun distance(point: Point, first: Point, second: Point): Float {
    val dx = second.across - first.across
    val dy = second.up - first.up
    val length = dx * dx + dy * dy
    val share = if (length == 0f) 0f else (((point.across - first.across) * dx + (point.up - first.up) * dy) / length).coerceIn(0f, 1f)
    return hypot(point.across - first.across - share * dx, point.up - first.up - share * dy)
}

fun thinned(points: List<Point>, tolerance: Float): List<Point> {
    if (points.size < 3) return points
    val keep = BooleanArray(points.size)
    keep[0] = true
    keep[points.lastIndex] = true
    val waiting = ArrayDeque(listOf(0 to points.lastIndex))
    while (waiting.isNotEmpty()) {
        val (from, until) = waiting.removeLast()
        val farthest = (from + 1 until until).maxByOrNull { distance(points[it], points[from], points[until]) } ?: continue
        if (distance(points[farthest], points[from], points[until]) <= tolerance) continue
        keep[farthest] = true
        waiting += from to farthest
        waiting += farthest to until
    }
    return points.filterIndexed { i, _ -> keep[i] }
}

fun straightened(points: List<Point>): List<Point> = if (points.size < 2) points else listOf(points.first(), points.last())
