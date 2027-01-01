package io.github.leonardroepcke.cards.core

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln
import kotlin.math.sqrt

private const val LONGEST_ID = 40
private const val CLOSE_ENOUGH = 0.12
private val german = mapOf("ä" to "ae", "ö" to "oe", "ü" to "ue", "ß" to "ss")
private val word = Regex("[\\p{L}\\p{N}]+")
private val spaces = Regex("\\s+")
private val common = (
    "the and for are was what which when how why does with that this from not you your can into has have its " +
        "der die das den dem des ein eine einer eines einem einen und oder ist sind war wie was wann warum mit von für auf nicht " +
        "wenn dann sub skills related verwandt definition beispiel quelle notizen ergänzt key idea ask misunderstanding id"
    ).split(" ").toSet()

fun slug(title: String): String {
    val short = title.substringBefore('(').ifBlank { title }.lowercase(Locale.ROOT)
    val spelled = german.entries.fold(short) { text, (from, into) -> text.replace(from, into) }
    val plain = Normalizer.normalize(spelled, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    val joined = plain.replace(Regex("[^a-z0-9]+"), "-").trim('-')
    val cut = if (joined.length <= LONGEST_ID) joined else joined.take(LONGEST_ID + 1).substringBeforeLast('-').take(LONGEST_ID)
    return cut.trim('-').ifEmpty { "card" }
}

fun freeId(wanted: String, taken: Set<String>): String =
    if (wanted !in taken) wanted else generateSequence(2) { it + 1 }.map { "$wanted-$it" }.first { it !in taken }

fun withId(text: String, id: String): String {
    val lines = text.split("\n")
    return (listOf(lines[0], lines[1].replaceFirst(Regex("^`id: [^`]+`"), "`id: $id`")) + lines.drop(2)).joinToString("\n")
}

fun emptyFile(subject: String): String =
    listOf("# ${subject.substringAfterLast('/').replaceFirstChar(Char::uppercase)} – cards", "", "---", "").joinToString("\n")

fun words(text: String): Set<String> =
    word.findAll(text.lowercase(Locale.ROOT)).map { it.value }.filter { it.length > 2 && it !in common }.toSet()

class Similar(cards: List<Card>) {
    private val known = cards.map { it to words(it.text) }
    private val frequency = known.flatMap { it.second }.groupingBy { it }.eachCount()

    fun to(text: String): List<Card> {
        val wanted = words(text)
        if (wanted.isEmpty()) return emptyList()
        return known.map { (card, own) -> card to closeness(wanted, own) }
            .filter { it.second >= CLOSE_ENOUGH }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun closeness(wanted: Set<String>, own: Set<String>): Double {
        val shared = wanted.filter { it in own }.sumOf(::weight)
        val size = sqrt(wanted.sumOf(::weight) * own.sumOf(::weight))
        return if (size == 0.0) 0.0 else shared / size
    }

    private fun weight(term: String): Double = ln(1.0 + (known.size + 1.0) / (frequency[term] ?: 1))
}

fun insertCard(subject: String, file: String, text: String): String {
    val blocks = parseBlocks(subject, file)
    val lines = linesOf(file)
    val neighbour = Similar(blocks.map(Block::card)).to(text).firstOrNull()
    val end = blocks.firstOrNull { it.card.key == neighbour?.key }?.end ?: lines.size
    val before = lines.take(end).dropLastWhile(String::isBlank)
    return (before + "" + text.split("\n") + "" + lines.drop(end)).dropLastWhile(String::isBlank).joinToString("\n", postfix = "\n")
}

fun writeCard(front: String, back: String, id: String, neighbours: List<Card>, related: List<Card>): String {
    val title = front.trim().replace(spaces, " ")
    val body = back.trim().lines().joinToString("\n") { line -> if (breaksCard(line)) " $line" else line.trimEnd() }
    val links = related.joinToString(", ") { it.title.substringBefore('(').trim() }
    val lines = when {
        neighbours.any { "**Definition:**" in it.text } ->
            listOf(
                "`id: $id` · Quelle: Notizen",
                if (title.endsWith("?")) "**Frage:** $title" else "",
                "**Definition:** $body",
                linkLine("Verwandt", links),
            )
        neighbours.any { "**Sub-skills:**" in it.text } -> listOf("`id: $id`", "**Sub-skills:** $body", linkLine("Related", links))
        else -> listOf("`id: $id`", "**Key idea:** $body", "**Ask:** ${question(title)}", linkLine("Related", links))
    }
    return (listOf("### $title") + lines.filter(String::isNotEmpty)).joinToString("\n")
}

fun composeCard(cards: List<Card>, similar: List<Card>, subject: String, draft: Draft, id: String?): Pair<String, String> {
    val used = id ?: freeId(slug(draft.front), cards.mapTo(HashSet(), Card::id))
    val related = similar.filter { it.subject == subject && it.id != used }.take(2)
    val text = writeCard(draft.front, draft.back, used, cards.filter { it.subject == subject }, related)
    return "$subject/$used" to text
}

private fun question(title: String) = if (title.endsWith("?")) title else "Explain in your own words: $title"

private fun linkLine(label: String, links: String) = if (links.isEmpty()) "" else "**$label:** $links"

private fun breaksCard(line: String) = line.startsWith("## ") || line.startsWith("### ") || line.startsWith("---")
