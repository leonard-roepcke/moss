package io.github.leonardroepcke.cards.core

private val lineBreak = Regex("\r\n|[\n\r\u000B\u000C\u001C\u001D\u001E\u0085\u2028\u2029]")
private val idLine = Regex("^`id: ([\\p{L}\\p{N}_-]+)`")
private val cardEnds = listOf("## ", "### ", "---")

data class Card(val key: String, val subject: String, val title: String, val text: String) {
    val id: String get() = key.substringAfterLast('/')
    val top: String get() = subject.substringBefore('/')
}

class DuplicateIds(val keys: List<String>) : IllegalStateException("duplicate ids: ${keys.joinToString()}")

data class Block(val card: Card, val start: Int, val end: Int)

fun linesOf(text: String): List<String> = text.split(lineBreak).let { if (it.last().isEmpty()) it.dropLast(1) else it }

fun cardPath(subject: String): String = "subjects/$subject/cards.md"

fun subjectOf(path: String): String? = path.removePrefix("subjects/").removeSuffix("/cards.md").takeIf { cardPath(it) == path }

fun parseBlocks(subject: String, text: String): List<Block> {
    val lines = linesOf(text)
    return (0 until lines.size - 1).mapNotNull { i ->
        val id = if (lines[i].startsWith("### ")) idLine.find(lines[i + 1])?.groupValues?.get(1) else null
        id?.let { name ->
            val end = (i + 2 until lines.size).firstOrNull { row -> cardEnds.any { lines[row].startsWith(it) } } ?: lines.size
            val body = lines.subList(i, end).joinToString("\n").trim()
            Block(Card("$subject/$name", subject, lines[i].drop(4).trim(), body), i, end)
        }
    }
}

fun parseCards(files: Map<String, String>): List<Card> {
    val cards = files.keys.sortedWith(::comparePaths).flatMap { subject -> parseBlocks(subject, files.getValue(subject)).map(Block::card) }
    val duplicates = cards.groupingBy(Card::key).eachCount().filterValues { it > 1 }.keys.sorted()
    if (duplicates.isNotEmpty()) throw DuplicateIds(duplicates)
    return cards
}

private fun comparePaths(first: String, second: String): Int {
    val left = "$first/cards.md".split("/")
    val right = "$second/cards.md".split("/")
    return left.zip(right).firstNotNullOfOrNull { (one, two) -> one.compareTo(two).takeIf { it != 0 } } ?: left.size.compareTo(right.size)
}
