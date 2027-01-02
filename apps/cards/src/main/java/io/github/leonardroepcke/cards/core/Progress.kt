package io.github.leonardroepcke.cards.core

import kotlinx.serialization.json.JsonElement
import java.time.LocalDate

val intervals = listOf(1, 2, 4, 8, 16, 32, 64)
private const val KEPT_REVIEWS = 20
private const val KEPT_NOTES = 8

data class Review(val date: String, val grade: Int, val task: String? = null, val from: Int? = null)

data class Entry(
    val level: Int,
    val due: String,
    val introduced: String,
    val history: List<Review> = emptyList(),
    val notes: List<String> = emptyList(),
    val rest: Map<String, JsonElement> = emptyMap(),
) {
    fun reviewOn(date: String): Review? = history.lastOrNull { it.date == date }
}

data class Progress(val cards: Map<String, Entry> = emptyMap(), val rest: Map<String, JsonElement> = emptyMap())

fun newEntry(today: LocalDate) = Entry(0, today.toString(), today.toString())

fun nextLevel(level: Int, grade: Int): Int = when (grade) {
    2 -> minOf(level + 1, intervals.size)
    1 -> maxOf(level, 1)
    else -> 1
}

fun dueAfter(level: Int, date: LocalDate, maxInterval: Int): String = date.plusDays(minOf(intervals[level - 1], maxInterval).toLong()).toString()

fun gradedEntry(entry: Entry, grade: Int, task: String?, today: LocalDate, maxInterval: Int = intervals.last()): Entry {
    val iso = today.toString()
    val last = entry.history.lastOrNull()?.takeIf { it.date == iso }
    val base = last?.from ?: entry.level
    val level = nextLevel(base, grade)
    val kept = if (last == null) entry.history else entry.history.dropLast(1)
    val text = task.orEmpty().ifEmpty { last?.task.orEmpty() }
    return entry.copy(
        level = level,
        due = dueAfter(level, today, maxInterval),
        history = (kept + Review(iso, grade, text, base)).takeLast(KEPT_REVIEWS),
    )
}

fun Entry.withNote(note: String): Entry = copy(notes = (notes + note).takeLast(KEPT_NOTES))

fun Entry.withHistory(reviews: List<Review>): Entry = copy(history = reviews.takeLast(KEPT_REVIEWS))

fun streak(entries: Map<String, Entry>, today: LocalDate): Int {
    val days = entries.values.flatMapTo(HashSet()) { entry -> entry.history.map(Review::date) }
    val start = if (today.toString() in days) today else today.minusDays(1)
    return generateSequence(start) { it.minusDays(1) }.takeWhile { it.toString() in days }.count()
}
