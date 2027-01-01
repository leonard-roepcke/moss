package io.github.leonardroepcke.notes.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.moss.ui.MossColors
import io.github.leonardroepcke.notes.core.pdf.FieldKind
import io.github.leonardroepcke.notes.core.pdf.FormField
import io.github.leonardroepcke.notes.core.pdf.Frame
import io.github.leonardroepcke.notes.core.pdf.PdfEdits
import io.github.leonardroepcke.notes.core.pdf.PdfPage
import io.github.leonardroepcke.notes.core.pdf.Pen
import io.github.leonardroepcke.notes.core.pdf.Point
import io.github.leonardroepcke.notes.core.pdf.REMARK_LINE
import io.github.leonardroepcke.notes.core.pdf.REMARK_SIZE
import io.github.leonardroepcke.notes.core.pdf.Remark
import io.github.leonardroepcke.notes.core.pdf.Stroke as PenStroke
import io.github.leonardroepcke.notes.core.pdf.remarkBox
import io.github.leonardroepcke.notes.core.pdf.straightened
import io.github.leonardroepcke.notes.core.pdf.thinned
import io.github.leonardroepcke.notes.core.pdf.touches
import io.github.leonardroepcke.notes.pdf.HIGHLIGHT_ALPHA
import io.github.leonardroepcke.notes.pdf.PageImages
import io.github.leonardroepcke.notes.pdf.newMarkId
import io.github.leonardroepcke.notes.session.PdfSession
import io.github.leonardroepcke.notes.session.PdfView
import kotlin.math.abs

enum class Tool { PEN, HIGHLIGHTER, TEXT, ERASER }

private const val PEN_WIDTH = 1.8f
private const val HIGHLIGHTER_WIDTH = 13f
private const val ERASER_REACH = 6f
private const val REMARK_GUESS = 0.55f

class RemarkDraft(val page: PdfPage, val at: Point, val text: String, val id: String?, val color: Int)

class PdfArtist(private val session: PdfSession, private val viewer: PdfViewer) {
    var tool by mutableStateOf<Tool?>(null)
        private set
    var colorIndex by mutableIntStateOf(0)
    var stroke by mutableStateOf<PenStroke?>(null)
        private set
    var writing by mutableStateOf<RemarkDraft?>(null)
    var frames: List<Frame> = emptyList()
    var colors: Map<Tool, List<Int>> = emptyMap()
    private var page: PdfPage? = null

    fun pick(next: Tool) {
        tool = if (tool == next) null else next
        colorIndex = 0
    }

    fun rest() {
        if (tool != null) tool = null
    }

    fun frame(page: PdfPage): Frame? = frames.getOrNull(page.index)?.turned(page.turn)

    fun pagePoint(touch: Touch): Point? = frame(touch.page)?.toPage(touch.point)

    private fun color(of: Tool): Int = colors[of]?.getOrNull(colorIndex) ?: 0

    fun actions(): DrawActions? = when (tool) {
        Tool.PEN, Tool.HIGHLIGHTER -> DrawActions(::begin, ::extend, ::finish) { stroke = null }
        Tool.ERASER -> DrawActions(::erase, { erase(it) }, { }, { })
        Tool.TEXT -> DrawActions({ viewer.touch(it) != null }, { lastSpot = it }, ::placeRemark, { lastSpot = null })
        null -> null
    }

    private var lastSpot: Offset? = null

    private fun begin(position: Offset): Boolean {
        val touch = viewer.touch(position) ?: return false
        val point = pagePoint(touch) ?: return false
        page = touch.page
        val marker = tool == Tool.HIGHLIGHTER
        val width = if (marker) HIGHLIGHTER_WIDTH else PEN_WIDTH
        stroke =
            PenStroke(
                newMarkId(),
                touch.page.index,
                listOf(point),
                color(if (marker) Tool.HIGHLIGHTER else Tool.PEN),
                width,
                if (marker) Pen.HIGHLIGHT else Pen.INK
            )
        return true
    }

    private fun extend(position: Offset) {
        val line = stroke ?: return
        val point = page?.let { viewer.touchOn(it, position) }?.let(::pagePoint) ?: return
        if (point != line.points.last()) stroke = line.copy(points = line.points + point)
    }

    private fun finish() {
        val line = stroke ?: return
        val points = if (line.pen == Pen.HIGHLIGHT && isLevel(line.points)) straightened(line.points) else thinned(line.points, 0.15f)
        session.change { it.with(line.copy(points = points)) }
        stroke = null
    }

    private fun isLevel(points: List<Point>): Boolean {
        val across = points.maxOf { it.across } - points.minOf { it.across }
        val up = points.maxOf { it.up } - points.minOf { it.up }
        return minOf(across, up) < HIGHLIGHTER_WIDTH * 0.7f && maxOf(across, up) > HIGHLIGHTER_WIDTH
    }

    private fun erase(position: Offset): Boolean {
        val touch = viewer.touch(position) ?: return false
        val point = pagePoint(touch) ?: return false
        val hit =
            marksOn(touch.page).filter { mark ->
                if (mark is PenStroke) touches(mark, point, ERASER_REACH) else mark is Remark && point in area(mark, touch.page)
            }
        hit.forEach { mark -> session.change("erase") { it.without(mark.id) } }
        return true
    }

    private fun marksOn(page: PdfPage) = session.history.value?.now?.marks.orEmpty().filter { it.page == page.index }

    private fun area(remark: Remark, page: PdfPage) =
        remarkBox(remark, frame(page)?.rotation ?: 0, remark.text.lines().maxOf { it.length } * remark.size * REMARK_GUESS).grown(ERASER_REACH)

    private fun placeRemark() {
        val touch = lastSpot?.let(viewer::touch) ?: return
        val point = pagePoint(touch) ?: return
        val known = marksOn(touch.page).filterIsInstance<Remark>().firstOrNull { point in area(it, touch.page) }
        writing =
            if (known !=
                null
            ) {
                RemarkDraft(touch.page, known.at, known.text, known.id, known.color)
            } else {
                RemarkDraft(touch.page, point, "", null, color(Tool.TEXT))
            }
    }

    fun finishRemark(draft: RemarkDraft, text: String) {
        writing = null
        session.change { edits ->
            when {
                text.isBlank() -> draft.id?.let(edits::without) ?: edits
                else -> edits.with(Remark(draft.id ?: newMarkId(), draft.page.index, draft.at, text.trimEnd(), draft.color, REMARK_SIZE))
            }
        }
    }
}

class PdfPainter(
    private val viewer: PdfViewer,
    private val images: PageImages,
    private val artist: PdfArtist,
    private val measurer: TextMeasurer,
    private val text: TextStyle,
    private val palette: MossColors
) {
    fun draw(scope: DrawScope, edits: PdfEdits, view: PdfView, fields: List<FormField>) = with(scope) {
        if (viewer.pages.isEmpty()) return@with
        viewer.visible.filter { it in viewer.pages.indices }.forEach { index ->
            val page = viewer.pages[index]
            val area = viewer.place(index)
            drawRect(Color.White, area.topLeft, area.size)
            images.best(page)?.let { drawImage(it, dstOffset = area.topLeft.round(), dstSize = area.size.round()) }
            images.details.filter { it.page == page && it.version == view.version }.forEach { detail ->
                val from = Offset(area.left + detail.cut.left * area.width, area.top + detail.cut.top * area.height)
                drawImage(
                    detail.image,
                    dstOffset = from.round(),
                    dstSize = Size((detail.cut.right - detail.cut.left) * area.width, (detail.cut.bottom - detail.cut.top) * area.height).round()
                )
            }
            drawRect(palette.line, area.topLeft, area.size, style = Stroke(1.dp.toPx() / 2))
            val frame = artist.frame(page) ?: return@forEach
            clipRect(area.left, area.top, area.right, area.bottom) {
                drawFields(fields.filter { it.page == page.index }, edits, view, frame, area)
                (edits.marks.filter { it.page == page.index } + listOfNotNull(artist.stroke?.takeIf { it.page == page.index })).forEach { mark ->
                    if (mark is PenStroke) {
                        drawStroke(mark, frame, area)
                    } else if (mark is Remark) {
                        drawRemark(mark, frame, area)
                    }
                }
            }
        }
    }

    private fun onScreen(point: Point, frame: Frame, area: Rect): Offset = frame.toView(point).let {
        Offset(area.left + it.across * area.width, area.top + it.up * area.height)
    }

    private fun DrawScope.drawStroke(stroke: PenStroke, frame: Frame, area: Rect) {
        val scale = area.width / frame.shownWidth
        val marker = stroke.pen == Pen.HIGHLIGHT
        val color = Color(0xFF000000 or stroke.color.toLong()).copy(alpha = if (marker) HIGHLIGHT_ALPHA else 1f)
        val first = onScreen(stroke.points.first(), frame, area)
        if (stroke.points.size == 1) return drawCircle(color, stroke.width * scale / 2, first)
        val path = Path().apply {
            moveTo(first.x, first.y)
            stroke.points.drop(1).forEach { point -> onScreen(point, frame, area).let { lineTo(it.x, it.y) } }
        }
        val pen = Stroke(stroke.width * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(path, color, style = pen, blendMode = if (marker) BlendMode.Multiply else BlendMode.SrcOver)
    }

    private fun DrawScope.drawRemark(remark: Remark, frame: Frame, area: Rect) {
        val scale = area.width / frame.shownWidth
        val style = text.copy(
            color = Color(0xFF000000 or remark.color.toLong()),
            fontSize = (remark.size * scale).toSp(),
            lineHeight = (remark.size * REMARK_LINE * scale).toSp()
        )
        drawText(measurer.measure(remark.text, style, softWrap = false), topLeft = onScreen(remark.at, frame, area))
    }

    private fun DrawScope.drawFields(fields: List<FormField>, edits: PdfEdits, view: PdfView, frame: Frame, area: Rect) = fields.forEach { field ->
        val corners = listOf(Point(field.box.left, field.box.bottom), Point(field.box.right, field.box.top)).map { onScreen(it, frame, area) }
        val from = Offset(minOf(corners[0].x, corners[1].x), minOf(corners[0].y, corners[1].y))
        val size = Size(abs(corners[0].x - corners[1].x), abs(corners[0].y - corners[1].y))
        drawRect(palette.highlight, from, size, alpha = 0.35f)
        val value = edits.fields[field.name]
        if (value == null || view.fields[field.name] == value) return@forEach
        drawRect(Color.White, from, size)
        val shown = if (field.kind != FieldKind.CHECK) {
            value
        } else if (value == field.onValue) {
            "\u2713"
        } else {
            ""
        }
        val style = text.copy(color = Color.Black, fontSize = (size.height * 0.55f).toSp(), lineHeight = (size.height * 0.7f).toSp())
        clipRect(from.x, from.y, from.x + size.width, from.y + size.height) {
            drawText(measurer.measure(shown, style), topLeft = from + Offset(size.height * 0.1f, size.height * 0.15f))
        }
    }
}

private fun Offset.round() = IntOffset(Math.round(x), Math.round(y))

private fun Size.round() = IntSize(Math.round(width).coerceAtLeast(1), Math.round(height).coerceAtLeast(1))
