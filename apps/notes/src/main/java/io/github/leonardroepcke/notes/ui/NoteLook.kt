package io.github.leonardroepcke.notes.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leonardroepcke.moss.ui.MossColors
import io.github.leonardroepcke.notes.core.Box
import io.github.leonardroepcke.notes.core.Look
import io.github.leonardroepcke.notes.core.Rendered
import io.github.leonardroepcke.notes.core.render

class NoteLook(private val palette: MossColors, private val cursorLines: IntRange?) : VisualTransformation {
    private var last: Pair<String, Rendered>? = null

    fun rendered(text: String): Rendered = last?.takeIf { it.first == text }?.second ?: render(text, cursorLines).also { last = text to it }

    override fun filter(text: AnnotatedString): TransformedText {
        val shown = rendered(text.text)
        val styled = AnnotatedString(shown.text, titleSpan(shown.text) + shown.spans.map { AnnotatedString.Range(style(it.look), it.start, it.end) })
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = shown.viewOffset(offset)

            override fun transformedToOriginal(offset: Int): Int = shown.sourceOffset(offset)
        }
        return TransformedText(styled, mapping)
    }

    private fun titleSpan(text: String): List<AnnotatedString.Range<SpanStyle>> {
        val end = text.indexOf('\n').let { if (it < 0) text.length else it }
        val first = text.firstOrNull()
        if (end == 0 || first == '\u2003' || first == '\u2022') return emptyList()
        return listOf(AnnotatedString.Range(SpanStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold), 0, end))
    }

    private fun style(look: Look): SpanStyle = when (look) {
        Look.HEADING_1 -> SpanStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Look.HEADING_2 -> SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Look.HEADING_3 -> SpanStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Look.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
        Look.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
        Look.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        Look.CODE -> SpanStyle(fontFamily = FontFamily.Monospace, background = palette.surfaceMuted)
        Look.QUOTE -> SpanStyle(color = palette.muted, fontStyle = FontStyle.Italic)
        Look.DONE -> SpanStyle(color = palette.muted, textDecoration = TextDecoration.LineThrough)
        Look.MARK -> SpanStyle(color = palette.muted)
    }

    override fun equals(other: Any?): Boolean = other is NoteLook && other.palette == palette && other.cursorLines == cursorLines

    override fun hashCode(): Int = palette.hashCode() * 31 + cursorLines.hashCode()
}

private fun place(layout: TextLayoutResult, box: Box, size: Float): Rect? {
    if (box.at >= layout.layoutInput.text.length) return null
    val line = layout.getLineForOffset(box.at)
    val middle = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2
    return Rect(Offset(layout.getHorizontalPosition(box.at, true), middle - size / 2), Size(size, size))
}

fun boxAt(layout: TextLayoutResult, boxes: List<Box>, tap: Offset, reach: Float): Box? =
    boxes.firstOrNull { box -> place(layout, box, reach * 1.8f)?.inflate(reach)?.contains(tap) == true }

fun DrawScope.drawBoxes(layout: TextLayoutResult, boxes: List<Box>, palette: MossColors) {
    val size = 18.dp.toPx()
    val corner = CornerRadius(5.dp.toPx())
    boxes.forEach { box ->
        val area = place(layout, box, size) ?: return@forEach
        if (!box.done) {
            drawRoundRect(palette.lineStrong, area.topLeft, area.size, corner, Stroke(1.6.dp.toPx()))
            return@forEach
        }
        drawRoundRect(palette.accent, area.topLeft, area.size, corner)
        val check = Path().apply {
            moveTo(area.left + size * 0.25f, area.top + size * 0.52f)
            lineTo(area.left + size * 0.43f, area.top + size * 0.70f)
            lineTo(area.left + size * 0.76f, area.top + size * 0.32f)
        }
        drawPath(check, palette.onAccent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
