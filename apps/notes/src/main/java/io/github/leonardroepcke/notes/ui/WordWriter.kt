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
import io.github.leonardroepcke.notes.core.TextChange
import io.github.leonardroepcke.notes.core.changeBetween
import io.github.leonardroepcke.notes.core.word.Mark
import io.github.leonardroepcke.notes.core.word.Paragraph
import io.github.leonardroepcke.notes.core.word.WordDocument
import io.github.leonardroepcke.notes.session.Caret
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

private class Handover(val from: Long, val text: String, val cursor: Int)

class WordWriter(val session: WordSession) {
    var active by mutableStateOf<Long?>(null)
        private set
    var selection by mutableStateOf(TextRange(1))
        private set
    var composition by mutableStateOf<TextRange?>(null)
        private set
    var focusCalls by mutableIntStateOf(0)
        private set
    private var handover: Handover? = null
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

    private fun textOf(id: Long): String = session.history.value?.now?.paragraph(id)?.let(::shownText).orEmpty()

    fun type(id: Long, next: TextFieldValue) {
        val late = handover
        if (late != null && id == late.from) return typeLate(late, next)
        handover = null
        if (id != active) return
        val old = textOf(id)
        if (!next.text.startsWith(GUARD) && next.text == old && selection.collapsed) {
            session.join(id)?.let { moveTo(it.paragraph, it.offset) }
            return
        }
        val guarded = if (next.text.startsWith(GUARD)) 1 else 0
        val text = next.text.substring(guarded)
        val change = changeBetween(old, text, (next.selection.end - guarded).coerceAtLeast(0))
        if (change == null && next.selection != selection) pending = emptyMap()
        selection = TextRange(next.selection.start + 1 - guarded, next.selection.end + 1 - guarded)
        composition = next.composition.takeIf { guarded == 1 }
        if (change != null) enter(id, change)
        if (active != id) handover = Handover(id, next.text, next.selection.end)
    }

    private fun enter(id: Long, change: TextChange) {
        val lines = change.insert.replace(GUARD, "").split('\n')
        val first = lines.first()
        if (first.isNotEmpty() || change.end > change.start) {
            session.type(id, change.start, change.end, first, if (first.isEmpty()) emptyMap() else pending)
        }
        var target = Caret(id, change.start + first.length)
        lines.drop(1).forEach { line ->
            target = session.split(target.paragraph, target.offset) ?: target
            if (line.isNotEmpty()) session.type(target.paragraph, 0, 0, line, emptyMap())
            target = target.copy(offset = line.length)
        }
        if (target.paragraph != id) moveTo(target.paragraph, target.offset)
    }

    private fun typeLate(late: Handover, next: TextFieldValue) {
        val id = active ?: return
        val change = changeBetween(late.text, next.text, next.selection.end) ?: return
        val shift = late.cursor - (selection.end - 1)
        if (change.start < shift) return
        handover = Handover(late.from, next.text, next.selection.end)
        enter(id, TextChange(change.start - shift, change.end - shift, change.insert))
        if (active == id) selection = TextRange(change.start - shift + change.insert.length + 1)
    }

    fun marksNow(document: WordDocument, paragraph: Paragraph): Set<Mark> {
        val start = selection.min - 1
        val end = selection.max - 1
        val spans = document.spans(paragraph)
        val touched = when {
            start != end -> spans.filter { it.start < end && it.end > start }
            start == 0 -> spans.take(1)
            else -> spans.filter { start > it.start && start <= it.end }.take(1)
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
