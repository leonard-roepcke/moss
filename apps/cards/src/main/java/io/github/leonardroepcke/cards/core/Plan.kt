package io.github.leonardroepcke.cards.core

import kotlinx.serialization.json.JsonElement
import java.time.LocalDate

data class Limits(val newPerDay: Int = 3, val maxReviews: Int = 20, val maxInterval: Int = intervals.last(), val paused: Boolean = false)

data class Focus(
    val name: String,
    val until: String,
    val subjects: Map<String, Map<String, JsonElement>> = emptyMap(),
    val setAside: Set<String> = emptySet(),
)

data class Config(val subjects: Map<String, Map<String, JsonElement>> = emptyMap(), val focus: Focus? = null)

data class SubjectPlan(
    val subject: String,
    val paused: Boolean = false,
    val due: List<Card> = emptyList(),
    val postponed: Int = 0,
    val fresh: List<Card> = emptyList(),
    val known: List<Card> = emptyList(),
)

data class Held(val date: String = "", val subjects: Set<String> = emptySet())

data class Day(val cards: List<Card>, val reviews: Int, val fresh: Int, val offered: List<Card>, val postponed: Int, val held: Held)

fun Config.activeFocus(today: LocalDate): Focus? = focus?.takeIf { today.toString() <= it.until }

fun Config.on(today: LocalDate): Config {
    val active = activeFocus(today) ?: return this
    val names = subjects.keys + active.subjects.keys
    return copy(subjects = names.associateWith { subjects[it].orEmpty() + active.subjects[it].orEmpty() })
}

fun Config.limits(subject: String, today: LocalDate): Limits = limitsFrom(on(today).subjects[subject].orEmpty())

fun Config.maxInterval(key: String, today: LocalDate): Int = limits(key.substringBefore('/'), today).maxInterval

fun withoutSetAside(cards: List<Card>, entries: Map<String, Entry>, focus: Focus?): List<Card> =
    cards.filter { it.key in entries || focus == null || it.key !in focus.setAside }

fun freshCount(limits: Limits, dueDates: List<String>, introducedToday: Int, today: LocalDate): Int =
    if (dueDates.any { it < today.toString() }) 0 else maxOf(0, limits.newPerDay - introducedToday)

fun planSubject(subject: String, cards: List<Card>, entries: Map<String, Entry>, limits: Limits, today: LocalDate): SubjectPlan {
    val iso = today.toString()
    val (started, untouched) = cards.partition { it.key in entries }
    val due = started.filter { entries.getValue(it.key).due <= iso }
        .sortedWith(compareBy({ entries.getValue(it.key).due }, { entries.getValue(it.key).level }))
    val introducedToday = started.count { entries.getValue(it.key).introduced == iso }
    return SubjectPlan(
        subject = subject,
        due = due.take(limits.maxReviews),
        postponed = maxOf(0, due.size - limits.maxReviews),
        fresh = untouched.take(freshCount(limits, due.map { entries.getValue(it.key).due }, introducedToday, today)),
        known = started.filter { entries.getValue(it.key).due > iso },
    )
}

fun planAll(
    cards: List<Card>,
    entries: Map<String, Entry>,
    config: Config,
    today: LocalDate,
    adjust: (String, Limits) -> Limits = { _, limits -> limits },
): List<SubjectPlan> {
    val focus = config.activeFocus(today)
    return cards.groupBy(Card::top).map { (subject, own) ->
        val limits = adjust(subject, config.limits(subject, today))
        if (limits.paused) SubjectPlan(subject, paused = true) else planSubject(subject, withoutSetAside(own, entries, focus), entries, limits, today)
    }
}

fun planDay(cards: List<Card>, entries: Map<String, Entry>, config: Config, today: LocalDate, before: Held): Day {
    val iso = today.toString()
    val done = entries.filterValues { it.introduced != iso && it.reviewOn(iso) != null }.keys.groupingBy { it.substringBefore('/') }.eachCount()
    val plans = planAll(cards, entries, config, today) { subject, limits ->
        limits.copy(maxReviews = maxOf(0, limits.maxReviews - (done[subject] ?: 0)))
    }
    val overdue = plans.filter { plan -> plan.due.any { entries.getValue(it.key).due < iso } }.map(SubjectPlan::subject)
    val held = Held(iso, (if (before.date == iso) before.subjects else emptySet()) + overdue)
    val (later, now) = plans.partition { it.subject in held.subjects }
    val due = interleave(plans.map(SubjectPlan::due))
    val fresh = interleave(now.map(SubjectPlan::fresh))
    return Day(due + fresh, due.size, fresh.size, interleave(later.map(SubjectPlan::fresh)), plans.sumOf(SubjectPlan::postponed), held)
}

fun <T> interleave(lists: List<List<T>>): List<T> =
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
