package io.github.leonardroepcke.notes.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import io.github.leonardroepcke.notes.core.changeBetween
import io.github.leonardroepcke.notes.core.word.Mark
import io.github.leonardroepcke.notes.core.word.Paragraph
import io.github.leonardroepcke.notes.core.word.WordDocument
import io.github.leonardroepcke.notes.session.WordSession

private const val GUARD = "\u200B"

class Styled(val text: String, val view: AnnotatedString, val edit: AnnotatedString)

fun styledText(document: WordDocument, paragraph: Paragraph): Styled {
    val text = shownText(paragraph)
    val spans = document.spans(paragraph).filter { it.marks.isNotEmpty() }
    val ranges = { shift: Int -> spans.map { AnnotatedString.Range(spanStyle(it.marks), it.start + shift, it.end + shift) } }
    return Styled(text, AnnotatedString(text, ranges(0)), AnnotatedString(GUARD + text, ranges(1)))
}

private fun spanStyle(marks: Set<Mark>) = SpanStyle(
    fontWeight = FontWeight.Bold.takeIf { Mark.BOLD in marks },
    fontStyle = FontStyle.Italic.takeIf { Mark.ITALIC in marks },
    textDecoration = listOfNotNull(
        TextDecoration.Underline.takeIf { Mark.UNDERLINE in marks },
        TextDecoration.LineThrough.takeIf { Mark.STRIKE in marks }
    )
        .takeIf { it.isNotEmpty() }?.let(TextDecoration::combine)
)

class WordWriter(val session: WordSession) {
    var active by mutableStateOf<Long?>(null)
        private set
    var selection by mutableStateOf(TextRange(1))
        private set
    var composition by mutableStateOf<TextRange?>(null)
        private set
    var focusCalls by mutableIntStateOf(0)
        private set
    private var pending by mutableStateOf<Map<Mark, Boolean>>(emptyMap())

    fun moveTo(paragraph: Long, offset: Int) {
        active = paragraph
        selection = TextRange(offset + 1)
        composition = null
        pending = emptyMap()
        focusCalls++
    }

    fun travel(step: () -> Unit) {
        composition = null
        step()
    }

    fun type(paragraph: Paragraph, old: String, next: TextFieldValue) {
        if (paragraph.id != active) return
        if (!next.text.startsWith(GUARD)) {
            if (next.text == old && selection.collapsed) session.join(paragraph.id) else replaceAll(paragraph, old, next)
            return
        }
        val text = next.text.substring(1)
        val change = changeBetween(old, text, next.selection.end - 1)
        if (change == null) {
            if (next.selection != selection) pending = emptyMap()
        } else if (change.insert == "\n") {
            if (change.end > change.start) session.type(paragraph.id, change.start, change.end, "", emptyMap())
            session.split(paragraph.id, change.start)
            return
        } else {
            session.type(
                paragraph.id,
                change.start,
                change.end,
                change.insert.replace(GUARD, ""),
                if (change.insert.isEmpty()) emptyMap() else pending
            )
        }
        selection = next.selection
        composition = next.composition
    }

    private fun replaceAll(paragraph: Paragraph, old: String, next: TextFieldValue) {
        val text = next.text.replace(GUARD, "")
        val change = changeBetween(old, text, next.selection.end) ?: return
        session.type(paragraph.id, change.start, change.end, change.insert, emptyMap())
        selection = TextRange(next.selection.end + 1)
        composition = null
    }

    fun marksNow(document: WordDocument, paragraph: Paragraph): Set<Mark> {
        val start = selection.min - 1
        val end = selection.max - 1
        val spans = document.spans(paragraph)
        val touched = if (start ==
            end
        ) {
            spans.filter { start > it.start && start <= it.end || (start == 0 && it.start == 0) }.take(1)
        } else {
            spans.filter { it.start < end && it.end > start }
        }
        val shared = Mark.entries.filter { mark -> touched.isNotEmpty() && touched.all { mark in it.marks } }.toSet()
        return shared + pending.filterValues { it }.keys - pending.filterValues { !it }.keys
    }

    fun toggle(document: WordDocument, paragraph: Paragraph, mark: Mark) {
        val enabled = mark !in marksNow(document, paragraph)
        if (selection.collapsed) {
            pending = pending + (mark to enabled)
        } else {
            session.mark(
                paragraph.id,
                selection.min - 1,
                selection.max - 1,
                mark,
                enabled
            )
        }
    }
}
