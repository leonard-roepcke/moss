package io.github.leonardroepcke.cards.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cards.core.Part
import io.github.leonardroepcke.cards.core.Span
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossColors
import io.github.leonardroepcke.moss.ui.Space

@Composable
fun RichText(parts: List<Part>, modifier: Modifier = Modifier, style: TextStyle = Moss.type.bodyLarge) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        parts.forEach { part ->
            when (part) {
                is Part.Line -> LineText(part, style)
                is Part.Code -> CodeText(part.text)
                is Part.Table -> TableText(part.rows)
            }
        }
    }
}

@Composable
private fun LineText(line: Part.Line, style: TextStyle) {
    Row(Modifier.padding(start = Space.lg * line.indent)) {
        if (line.marker.isNotEmpty()) Text(line.marker, Modifier.widthIn(min = 20.dp).padding(end = Space.xs), Moss.colors.muted, style = style)
        Text(styled(line.spans, Moss.colors), color = Moss.colors.ink, style = style)
    }
}

@Composable
private fun CodeText(code: String) {
    val shape = MaterialTheme.shapes.small
    Row(Modifier.fillMaxWidth().clip(shape).background(Moss.colors.surfaceMuted).horizontalScroll(rememberScrollState()).padding(Space.md)) {
        Text(code, color = Moss.colors.ink, style = Moss.type.bodySmall.copy(fontFamily = FontFamily.Monospace), softWrap = false)
    }
}

@Composable
private fun TableText(rows: List<List<List<Span>>>) {
    Column {
        rows.forEachIndexed { i, cells ->
            Row(Modifier.fillMaxWidth().padding(vertical = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                cells.forEach { cell ->
                    val weight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal
                    Text(styled(cell, Moss.colors), Modifier.weight(1f), Moss.colors.ink, style = Moss.type.bodySmall, fontWeight = weight)
                }
            }
            HorizontalDivider(color = Moss.colors.line)
        }
    }
}

private fun styled(spans: List<Span>, colors: MossColors): AnnotatedString = buildAnnotatedString {
    spans.forEach { span ->
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.SemiBold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
            fontFamily = if (span.code) FontFamily.Monospace else null,
            background = if (span.code) colors.surfaceMuted else colors.surface.copy(alpha = 0f),
        )
        withStyle(style) { append(span.text) }
    }
}
