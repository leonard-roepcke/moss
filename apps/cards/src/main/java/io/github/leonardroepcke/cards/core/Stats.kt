package io.github.leonardroepcke.cards.core

import java.time.LocalDate

data class Weak(val card: Card, val mistakes: Int, val level: Int, val notes: List<String>)

data class SubjectStats(
    val subject: String,
    val started: Int,
    val total: Int,
    val dueToday: Int,
    val nextWeek: Int,
    val levels: List<Int>,
    val weak: List<Weak>,
    val paused: Boolean = false,
)

data class Stats(val streak: Int, val subjects: List<SubjectStats>, val week: List<Int>)

fun mistakes(entry: Entry): Int = entry.history.takeLast(5).count { it.grade == 0 }

fun subjectStats(subject: String, cards: List<Card>, entries: Map<String, Entry>, today: LocalDate): SubjectStats {
    val iso = today.toString()
    val week = today.plusDays(7).toString()
    val started = cards.mapNotNull { card -> entries[card.key]?.let { card to it } }
    val weak = started.filter { (_, entry) -> mistakes(entry) > 0 || entry.notes.isNotEmpty() }
        .sortedWith(compareBy({ -mistakes(it.second) }, { it.second.level }))
        .take(5)
        .map { (card, entry) -> Weak(card, mistakes(entry), entry.level, entry.notes.takeLast(2)) }
    return SubjectStats(
        subject = subject,
        started = started.size,
        total = cards.size,
        dueToday = started.count { it.second.due <= iso },
        nextWeek = started.count { it.second.due > iso && it.second.due <= week },
        levels = (0..intervals.size).map { level -> started.count { it.second.level == level } },
        weak = weak,
    )
}

fun statsOf(cards: List<Card>, entries: Map<String, Entry>, config: Config, today: LocalDate): Stats {
    val limits = cards.map(Card::top).distinct().associateWith { config.limits(it, today) }
    val open = cards.filter { !limits.getValue(it.top).paused }.mapNotNull { entries[it.key]?.due }
    return Stats(
        streak = streak(entries, today),
        subjects = cards.groupBy(Card::top).map { (subject, own) ->
            subjectStats(subject, own, entries, today).copy(paused = limits.getValue(subject).paused)
        },
        week = (1..7).map { ahead -> today.plusDays(ahead.toLong()).toString() }.map { day -> open.count { it == day } },
    )
}
