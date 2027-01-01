package io.github.leonardroepcke.notes.core

enum class LineKind { PLAIN, HEADING, BULLET, NUMBER, TASK, DONE, QUOTE }

data class Line(val start: Int, val end: Int, val kind: LineKind, val markStart: Int, val markEnd: Int, val level: Int = 0)

enum class Look { HEADING_1, HEADING_2, HEADING_3, BOLD, ITALIC, STRIKE, CODE, QUOTE, DONE, MARK }

data class LookSpan(val start: Int, val end: Int, val look: Look)

data class Box(val at: Int, val source: Int, val done: Boolean)

class Rendered(val text: String, val spans: List<LookSpan>, val boxes: List<Box>, private val toView: IntArray, private val toSource: IntArray) {
    fun viewOffset(source: Int): Int = toView[source.coerceIn(toView.indices)]

    fun sourceOffset(view: Int): Int = toSource[view.coerceIn(toSource.indices)]
}

data class Draft(val text: String, val start: Int, val end: Int = start)

private val lineMark = Regex("""^(\s*)(?:(#{1,6}) |([-*+]) \[([ xX])\] |([-*+]) |(\d{1,9})([.)]) |> ?)""")
private const val BOX_SPACE = "\u2003\u2002"

fun lineAt(text: String, offset: Int): Line {
    val start = text.lastIndexOf('\n', offset - 1) + 1
    val end = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
    return readLine(text, start, end)
}

fun linesOf(text: String): List<Line> {
    val lines = mutableListOf<Line>()
    var start = 0
    while (true) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        lines += readLine(text, start, end)
        if (end == text.length) return lines
        start = end + 1
    }
}

private fun readLine(text: String, start: Int, end: Int): Line {
    val match = lineMark.find(text.substring(start, end)) ?: return Line(start, end, LineKind.PLAIN, start, start)
    val (indent, hashes, _, check, bullet, number) = match.destructured
    val kind = when {
        hashes.isNotEmpty() -> LineKind.HEADING
        check == " " -> LineKind.TASK
        check.isNotEmpty() -> LineKind.DONE
        bullet.isNotEmpty() -> LineKind.BULLET
        number.isNotEmpty() -> LineKind.NUMBER
        else -> LineKind.QUOTE
    }
    return Line(start, end, kind, start + indent.length, start + match.value.length, hashes.length)
}

private class Style(val pattern: Regex, val look: Look, val mark: Int)

private val inline = listOf(
    Style(Regex("`[^`\n]+`"), Look.CODE, 1),
    Style(Regex("""\*\*(?=\S)[^\n]+?(?<=\S)\*\*"""), Look.BOLD, 2),
    Style(Regex("""~~(?=\S)[^\n]+?(?<=\S)~~"""), Look.STRIKE, 2),
    Style(Regex("""(?<![\p{L}\p{N}*])\*(?=[^\s*])[^*\n]*?(?<=[^\s*])\*(?![\p{L}\p{N}*])"""), Look.ITALIC, 1),
    Style(Regex("""(?<![\p{L}\p{N}_])_(?=[^\s_])[^_\n]*?(?<=[^\s_])_(?![\p{L}\p{N}_])"""), Look.ITALIC, 1)
)

private class Change(val start: Int, val end: Int, val shown: String)

fun render(text: String, cursorLines: IntRange?): Rendered {
    val spans = mutableListOf<LookSpan>()
    val changes = mutableListOf<Change>()
    val boxes = mutableListOf<Box>()
    linesOf(text).forEach { line ->
        val active = cursorLines != null && line.start <= cursorLines.last && line.end >= cursorLines.first
        renderMark(line, active, spans, changes, boxes)
        renderInline(text, line, active, spans, changes)
    }
    return assemble(text, spans, changes, boxes)
}

private fun renderMark(line: Line, active: Boolean, spans: MutableList<LookSpan>, changes: MutableList<Change>, boxes: MutableList<Box>) {
    when (line.kind) {
        LineKind.HEADING -> {
            spans += LookSpan(line.start, line.end, listOf(Look.HEADING_1, Look.HEADING_2, Look.HEADING_3)[line.level.coerceIn(1, 3) - 1])
            if (active) spans += LookSpan(line.markStart, line.markEnd, Look.MARK) else changes += Change(line.markStart, line.markEnd, "")
        }
        LineKind.TASK, LineKind.DONE -> {
            boxes += Box(line.markStart, line.markStart, line.kind == LineKind.DONE)
            changes += Change(line.markStart, line.markEnd, BOX_SPACE)
            if (line.kind == LineKind.DONE) spans += LookSpan(line.markEnd, line.end, Look.DONE)
        }
        LineKind.BULLET -> changes += Change(line.markStart, line.markStart + 1, "\u2022 ")
        LineKind.NUMBER -> spans += LookSpan(line.markStart, line.markEnd, Look.MARK)
        LineKind.QUOTE -> spans += LookSpan(line.start, line.end, Look.QUOTE)
        LineKind.PLAIN -> Unit
    }
}

private fun renderInline(text: String, line: Line, active: Boolean, spans: MutableList<LookSpan>, changes: MutableList<Change>) {
    val content = text.substring(line.markEnd, line.end)
    if (content.none { it in "*_`~" }) return
    val taken = mutableListOf<IntRange>()
    inline.forEach { style ->
        style.pattern.findAll(content).filter { match ->
            style.look == Look.CODE || taken.none {
                match.range.first in it || match.range.last in it
            }
        }.forEach { match ->
            val start = line.markEnd + match.range.first
            val end = line.markEnd + match.range.last + 1
            if (style.look == Look.CODE) taken += match.range
            spans += LookSpan(start, end, style.look)
            listOf(start to start + style.mark, end - style.mark to end).forEach { (from, until) ->
                if (active) spans += LookSpan(from, until, Look.MARK) else changes += Change(from, until, "")
            }
        }
    }
}

private fun assemble(text: String, spans: List<LookSpan>, changes: List<Change>, boxes: List<Box>): Rendered {
    val toView = IntArray(text.length + 1)
    val shown = StringBuilder(text.length)
    val sources = ArrayList<Int>(text.length + 1)
    var at = 0
    val keep = { until: Int ->
        while (at < until) {
            toView[at] = shown.length
            shown.append(text[at])
            sources += at++
        }
    }
    changes.sortedBy { it.start }.filter { it.end > it.start }.forEach { change ->
        if (change.start < at) return@forEach
        keep(change.start)
        val from = shown.length
        shown.append(change.shown)
        repeat(change.shown.length) { sources += change.end }
        while (at < change.end) toView[at++] = if (at - 1 == change.start) from else shown.length
    }
    keep(text.length)
    toView[text.length] = shown.length
    sources += text.length
    val view = { offset: Int -> toView[offset] }
    val movedSpans = spans.map { LookSpan(view(it.start), view(it.end), it.look) }.filter { it.end > it.start }
    return Rendered(shown.toString(), movedSpans, boxes.map { it.copy(at = view(it.at)) }, toView, sources.toIntArray())
}

fun toggleBox(text: String, source: Int): String {
    val line = lineAt(text, source)
    if (line.kind != LineKind.TASK && line.kind != LineKind.DONE) return text
    val at = line.markStart + 3
    return text.replaceRange(at, at + 1, if (line.kind == LineKind.TASK) "x" else " ")
}

fun afterTyping(old: Draft, new: Draft): Draft = when {
    isEnter(old, new) -> continueList(old, new)
    isBackspace(old, new) -> removeMark(old) ?: new
    else -> new
}

private fun isEnter(old: Draft, new: Draft): Boolean =
    old.start == old.end && new.text.length == old.text.length + 1 && new.start == old.start + 1 && new.text[old.start] == '\n' &&
        new.text.startsWith(old.text.substring(0, old.start))

private fun isBackspace(old: Draft, new: Draft): Boolean =
    old.start == old.end && new.text.length == old.text.length - 1 && new.start == old.start - 1

private fun continueList(old: Draft, new: Draft): Draft {
    val line = lineAt(old.text, old.start)
    if (line.kind == LineKind.PLAIN || line.kind == LineKind.HEADING || old.start < line.markEnd) return new
    if (old.text.substring(line.markEnd, line.end).isBlank()) return Draft(old.text.removeRange(line.start, line.end), line.start)
    val mark = old.text.substring(line.start, line.markEnd)
    val next = when (line.kind) {
        LineKind.DONE -> mark.replace(Regex("\\[[xX]]"), "[ ]")
        LineKind.NUMBER -> Regex("\\d+").replace(mark) { "${it.value.toLong() + 1}" }
        else -> mark
    }
    return Draft(new.text.replaceRange(new.start, new.start, next), new.start + next.length)
}

private fun removeMark(old: Draft): Draft? {
    val line = lineAt(old.text, old.start)
    if (line.kind != LineKind.TASK && line.kind != LineKind.DONE && line.kind != LineKind.BULLET || old.start != line.markEnd) return null
    return Draft(old.text.removeRange(line.markStart, line.markEnd), line.markStart)
}

fun toggleLine(draft: Draft, kind: LineKind): Draft {
    val lines = linesOf(draft.text).filter { it.end >= draft.start && it.start <= draft.end }
    val same = lines.all { it.kind == kind || (kind == LineKind.TASK && it.kind == LineKind.DONE) }
    return lines.asReversed().fold(draft) { state, line ->
        val number = lines.indexOf(line) + 1
        val level = if (kind == LineKind.HEADING && line.kind == LineKind.HEADING && line.level < 3) line.level + 1 else 0
        val mark = if (level > 0) {
            "#".repeat(level) + " "
        } else if (same) {
            ""
        } else {
            markFor(kind, number)
        }
        val shift = mark.length - (line.markEnd - line.markStart)
        val moved = { offset: Int ->
            if (offset < line.markStart) offset else maxOf(line.markStart + mark.length, offset + shift).coerceAtLeast(line.markStart)
        }
        Draft(state.text.replaceRange(line.markStart, line.markEnd, mark), moved(state.start), moved(state.end))
    }
}

private fun markFor(kind: LineKind, number: Int): String = when (kind) {
    LineKind.HEADING -> "# "
    LineKind.TASK -> "- [ ] "
    LineKind.DONE -> "- [x] "
    LineKind.BULLET -> "- "
    LineKind.NUMBER -> "$number. "
    LineKind.QUOTE -> "> "
    LineKind.PLAIN -> ""
}

fun toggleInline(draft: Draft, mark: String): Draft {
    val (text, start, end) = draft
    val outside = start >= mark.length && text.startsWith(mark, start - mark.length) && text.startsWith(mark, end)
    if (outside) {
        return Draft(
            text.removeRange(end, end + mark.length).removeRange(start - mark.length, start),
            start - mark.length,
            end - mark.length
        )
    }
    val chosen = text.substring(start, end)
    val inside = chosen.length >= mark.length * 2 && chosen.startsWith(mark) && chosen.endsWith(mark)
    if (inside) return Draft(text.replaceRange(start, end, chosen.removeSurrounding(mark)), start, end - mark.length * 2)
    return Draft(text.replaceRange(start, end, mark + chosen + mark), start + mark.length, end + mark.length)
}
