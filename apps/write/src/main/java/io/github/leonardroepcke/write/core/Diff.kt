package io.github.leonardroepcke.write.core

sealed interface Piece {
    val shown: String

    data class Same(override val shown: String) : Piece

    data class Change(
        val old: String,
        val new: String,
        val why: String = "",
        val alternatives: List<String> = emptyList(),
        override val shown: String = new,
    ) : Piece
}

private val tokenPattern = Regex("""\s+|[\p{L}\p{M}\p{N}]+(?:['’-][\p{L}\p{M}\p{N}]+)*|.""")
private const val MAX_CELLS = 6_000_000L
private const val MAX_MERGED_WORDS = 8

fun List<Piece>.joined(): String = joinToString("") { it.shown }

fun List<Piece>.choose(index: Int, wording: String): List<Piece> =
    mapIndexed { i, piece -> if (i == index && piece is Piece.Change) piece.copy(shown = wording) else piece }

fun pieces(before: String, answer: Answer): List<Piece> =
    answer.notes.fold(diff(before, answer.text)) { found, note -> found.explain(note) }

fun diff(before: String, after: String): List<Piece> {
    val old = tokenPattern.findAll(before).map { it.value }.toList()
    val new = tokenPattern.findAll(after).map { it.value }.toList()
    val head = old.zip(new).takeWhile { (left, right) -> left == right }.size
    val tail = old.drop(head).asReversed().zip(new.drop(head).asReversed()).takeWhile { (left, right) -> left == right }.size
    val middle = diffTokens(old.subList(head, old.size - tail), new.subList(head, new.size - tail))
    return (listOf(same(old.take(head))) + middle + same(old.takeLast(tail))).compacted()
}

private fun same(tokens: List<String>) = Piece.Same(tokens.joinToString(""))

private fun diffTokens(old: List<String>, new: List<String>): List<Piece> {
    if (old.isEmpty() || new.isEmpty() || old.size.toLong() * new.size > MAX_CELLS) {
        return listOf(Piece.Change(old.joinToString(""), new.joinToString("")))
    }
    val width = new.size + 1
    val lengths = commonLengths(old, new)
    val found = mutableListOf<Piece>()
    var left = 0
    var right = 0
    while (left < old.size || right < new.size) {
        val matches = left < old.size && right < new.size && old[left] == new[right]
        val dropOld = left < old.size && (right == new.size || lengths[(left + 1) * width + right] >= lengths[left * width + right + 1])
        when {
            matches -> found += Piece.Same(old[left++]).also { right++ }
            dropOld -> found += Piece.Change(old[left++], "")
            else -> found += Piece.Change("", new[right++])
        }
    }
    return found
}

private fun commonLengths(old: List<String>, new: List<String>): IntArray {
    val width = new.size + 1
    val lengths = IntArray((old.size + 1) * width)
    for (row in old.indices.reversed()) {
        for (column in new.indices.reversed()) {
            lengths[row * width + column] = if (old[row] == new[column]) {
                lengths[(row + 1) * width + column + 1] + 1
            } else {
                maxOf(lengths[(row + 1) * width + column], lengths[row * width + column + 1])
            }
        }
    }
    return lengths
}

private fun List<Piece>.compacted(): List<Piece> {
    val result = mutableListOf<Piece>()
    filterNot { it is Piece.Same && it.shown.isEmpty() || it is Piece.Change && it.old.isEmpty() && it.new.isEmpty() }.forEach { piece ->
        val last = result.lastOrNull()
        val gap = last as? Piece.Same
        val earlier = result.getOrNull(result.size - 2) as? Piece.Change
        when {
            last is Piece.Same && piece is Piece.Same -> result[result.lastIndex] = Piece.Same(last.shown + piece.shown)
            last is Piece.Change && piece is Piece.Change -> result[result.lastIndex] = Piece.Change(last.old + piece.old, last.new + piece.new)
            gap != null && gap.shown.isBlank() && '\n' !in gap.shown && earlier != null && piece is Piece.Change -> {
                result.removeAt(result.lastIndex)
                result[result.lastIndex] = Piece.Change(earlier.old + gap.shown + piece.old, earlier.new + gap.shown + piece.new)
            }
            else -> result += piece
        }
    }
    return result
}

private data class Span(val start: Int, val end: Int) {
    fun touches(other: Span): Boolean = start < other.end && other.start < end ||
        other.start == other.end && other.start in start..end ||
        start == end && start in other.start..other.end
}

private fun List<Piece>.spans(): List<Span> {
    var offset = 0
    return map { piece -> Span(offset, offset + piece.shown.length).also { offset = it.end } }
}

private fun List<Piece>.explain(note: Note): List<Piece> {
    if (note.to.isEmpty()) return explainRemoval(note)
    val spans = spans()
    val wanted = occurrences(joined(), note.to)
        .firstOrNull { span -> indices.any { this[it] is Piece.Change && spans[it].touches(span) } }
        ?: return this
    val touched = indices.filter { this[it] is Piece.Change && spans[it].touches(wanted) }
    if (touched.any { (this[it] as Piece.Change).why.isNotEmpty() }) return this
    val whole = Span(minOf(wanted.start, spans[touched.first()].start), maxOf(wanted.end, spans[touched.last()].end))
    val text = joined()
    val lead = text.substring(whole.start, wanted.start)
    val trail = text.substring(wanted.end, whole.end)
    val fits = lead.isBlank() && trail.isBlank() && note.to.split(' ').size <= MAX_MERGED_WORDS
    if (!fits) return mapIndexed { i, piece -> if (i in touched) (piece as Piece.Change).copy(why = note.why) else piece }
    return merged(whole, note.why, note.alternatives.map { lead + it + trail })
}

private fun List<Piece>.explainRemoval(note: Note): List<Piece> {
    val index = indexOfFirst { it is Piece.Change && it.new.isBlank() && it.why.isEmpty() && it.old.trim() == note.from }
    return mapIndexed { i, piece -> if (i == index) (piece as Piece.Change).copy(why = note.why) else piece }
}

private fun occurrences(text: String, wanted: String): Sequence<Span> =
    generateSequence(text.indexOf(wanted)) { text.indexOf(wanted, it + 1) }
        .takeWhile { it >= 0 }
        .map { Span(it, it + wanted.length) }
        .filter { span -> !joinsWord(text, span.start) && !joinsWord(text, span.end) }

private fun joinsWord(text: String, position: Int): Boolean =
    position in 1 until text.length && text[position - 1].isLetterOrDigit() && text[position].isLetterOrDigit()

private fun List<Piece>.merged(whole: Span, why: String, alternatives: List<String>): List<Piece> {
    val before = mutableListOf<Piece>()
    val after = mutableListOf<Piece>()
    var old = ""
    var new = ""
    zip(spans()).forEach { (piece, span) ->
        when {
            piece is Piece.Change && span.touches(whole) && span.start >= whole.start && span.end <= whole.end -> {
                old += piece.old
                new += piece.new
            }
            piece is Piece.Same && span.touches(whole) -> {
                val from = (whole.start - span.start).coerceAtLeast(0)
                val until = (whole.end - span.start).coerceAtMost(piece.shown.length)
                before += Piece.Same(piece.shown.substring(0, from))
                old += piece.shown.substring(from, until)
                new += piece.shown.substring(from, until)
                after += Piece.Same(piece.shown.substring(until))
            }
            span.end <= whole.start -> before += piece
            else -> after += piece
        }
    }
    return (before + Piece.Change(old, new, why, alternatives) + after).filter { it !is Piece.Same || it.shown.isNotEmpty() }
}
