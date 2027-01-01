package io.github.leonardroepcke.cards.core

data class Span(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false)

sealed interface Part {
    data class Line(val spans: List<Span>, val marker: String = "", val indent: Int = 0) : Part

    data class Code(val text: String) : Part

    data class Table(val rows: List<List<List<Span>>>) : Part
}

private val item = Regex("""^(\s*)([-*]|\d+\.)\s+(.*)$""")
private val divider = Regex("""^\s*\|[\s:|-]+\|?\s*$""")
private const val FENCE = "```"

fun partsOf(text: String): List<Part> {
    val lines = linesOf(text)
    val parts = mutableListOf<Part>()
    var i = 0
    while (i < lines.size) {
        val rest = lines.subList(i, lines.size)
        val line = rest.first()
        i += when {
            line.trimStart().startsWith(FENCE) -> rest.drop(1).takeWhile { !it.trimStart().startsWith(FENCE) }.let {
                parts += Part.Code(it.joinToString("\n"))
                it.size + 2
            }
            line.trimStart().startsWith("|") -> rest.takeWhile { it.trimStart().startsWith("|") }.let {
                parts += Part.Table(it.filterNot(divider::matches).map(::cellsOf))
                it.size
            }
            else -> {
                if (line.isNotBlank()) parts += lineOf(line)
                1
            }
        }
    }
    return parts
}

private fun lineOf(line: String): Part.Line {
    val found = item.find(line) ?: return Part.Line(spansOf(line.trim()), indent = if (line.startsWith("  ")) 1 else 0)
    val (space, marker, text) = found.destructured
    return Part.Line(spansOf(text), if (marker.endsWith(".")) marker else "•", space.length / 2)
}

private fun cellsOf(line: String): List<List<Span>> {
    val cells = mutableListOf(StringBuilder())
    var code = false
    line.trim().removePrefix("|").removeSuffix("|").forEach { char ->
        if (char == '`') code = !code
        if (char == '|' && !code) cells.add(StringBuilder()) else cells.last().append(char)
    }
    return cells.map { spansOf(it.trim().toString()) }
}

fun spansOf(text: String, style: Span = Span("")): List<Span> {
    val spans = mutableListOf<Span>()
    val plain = StringBuilder()
    val flush = {
        if (plain.isNotEmpty()) spans += style.copy(text = plain.toString())
        plain.clear()
    }
    var i = 0
    while (i < text.length) {
        val mark = listOf("`", "**", "*").firstOrNull { text.startsWith(it, i) }
        val end = mark?.let { closing(text, i, it) } ?: -1
        if (mark == null || end < 0) {
            val step = mark?.length ?: 1
            plain.append(text, i, i + step)
            i += step
            continue
        }
        flush()
        val inside = text.substring(i + mark.length, end)
        when (mark) {
            "`" -> spans += style.copy(text = inside, code = true)
            "**" -> spans += spansOf(inside, style.copy(bold = true))
            else -> spans += spansOf(inside, style.copy(italic = true))
        }
        i = end + mark.length
    }
    flush()
    return spans
}

private fun closing(text: String, start: Int, mark: String): Int {
    val from = start + mark.length
    if (mark != "`" && text.getOrNull(from)?.isWhitespace() != false) return -1
    val end = generateSequence(text.indexOf(mark, from)) { text.indexOf(mark, it + 1) }
        .takeWhile { it >= 0 }
        .firstOrNull { mark == "`" || !text[it - 1].isWhitespace() && !insideCode(text, from, it) }
    return end?.takeIf { it > from } ?: -1
}

private fun insideCode(text: String, from: Int, end: Int): Boolean = text.substring(from, end).count { it == '`' } % 2 == 1
