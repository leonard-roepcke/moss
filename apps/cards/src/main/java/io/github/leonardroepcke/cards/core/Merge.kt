package io.github.leonardroepcke.cards.core

import java.time.LocalDate

const val CATCH_ALL = "chat"
const val FIRST_SUBJECT = "general"

sealed interface Event {
    val id: String
    val key: String
}

data class ReviewEvent(
    override val id: String,
    override val key: String,
    val date: String,
    val grade: Int,
    val task: String,
    val notes: List<String> = emptyList(),
    val seen: Review? = null,
) : Event

data class AddEvent(
    override val id: String,
    override val key: String,
    val text: String,
    val front: String = "",
    val back: String = "",
) : Event

fun Event.moved(keys: Map<String, String>): Event = when (this) {
    is ReviewEvent -> copy(key = keys[key] ?: key)
    is AddEvent -> this
}

data class Library(val files: Map<String, String> = emptyMap(), val progress: Progress = Progress(), val config: Config = Config())

data class Merged(val library: Library, val moved: Map<String, String>)

fun merge(base: Library, events: List<Event>): Merged {
    val added = events.filterIsInstance<AddEvent>().fold(Merged(base, emptyMap()), ::withCard)
    val keys = parseCards(added.library.files).map(Card::key)
    val reviews = lastPerDay(events.filterIsInstance<ReviewEvent>())
    val entries = LinkedHashMap(added.library.progress.cards)
    reviews.forEach { review ->
        val key = currentKey(added.moved[review.key] ?: review.key, keys)
        entries[key] = reviewed(entries[key], review) { date -> base.config.maxInterval(key, date) }
    }
    return added.copy(library = added.library.copy(progress = added.library.progress.copy(cards = entries)))
}

private fun lastPerDay(reviews: List<ReviewEvent>): List<ReviewEvent> =
    reviews.groupBy { it.key to it.date }.values
        .map { same -> same.last().copy(seen = same.first().seen, notes = same.flatMap(ReviewEvent::notes)) }
        .sortedBy(ReviewEvent::date)

private fun currentKey(key: String, keys: List<String>): String =
    if (key in keys) key else keys.filter { it.endsWith("/" + key.substringAfterLast('/')) }.singleOrNull() ?: key

private fun withCard(before: Merged, event: AddEvent): Merged {
    val files = before.library.files
    val wanted = event.key.substringBeforeLast('/')
    val subject = if (wanted in files || CATCH_ALL !in files) wanted else CATCH_ALL
    val file = files[subject] ?: emptyFile(subject)
    val sameKey = "$subject/${event.key.substringAfterLast('/')}"
    val present = parseBlocks(subject, file).any { it.card.key == sameKey && it.card.text == event.text }
    val taken = parseCards(files).mapTo(HashSet(), Card::id)
    val id = if (present) sameKey.substringAfterLast('/') else freeId(event.key.substringAfterLast('/'), taken)
    val text = if (present) file else insertCard(subject, file, withId(event.text, id))
    val moved = if ("$subject/$id" == event.key) before.moved else before.moved + (event.key to "$subject/$id")
    return Merged(before.library.copy(files = files + (subject to text)), moved)
}

fun reviewed(entry: Entry?, event: ReviewEvent, maxInterval: (LocalDate) -> Int): Entry {
    val date = LocalDate.parse(event.date)
    val start = (entry ?: newEntry(date)).let { it.copy(introduced = minOf(it.introduced, event.date)) }
    val present = start.reviewOn(event.date)
    val agreed = if (present == null || present == event.seen) event else bothCount(present, event)
    val graded = if (start.history.any { it.date > event.date }) {
        inserted(start, agreed, maxInterval)
    } else {
        gradedEntry(start, agreed.grade, agreed.task, date, maxInterval(date))
    }
    return event.notes.fold(graded, Entry::withNote)
}

private fun bothCount(other: Review, event: ReviewEvent): ReviewEvent {
    val theirs = "${other.task.orEmpty()} (graded ${other.grade})".trim()
    val ours = "${event.task} (graded ${event.grade})".trim()
    return event.copy(grade = minOf(other.grade, event.grade), task = "$theirs + $ours")
}

private fun inserted(entry: Entry, event: ReviewEvent, maxInterval: (LocalDate) -> Int): Entry {
    val earlier = entry.history.filter { it.date < event.date }
    val later = entry.history.filter { it.date > event.date }
    val base = entry.reviewOn(event.date)?.from ?: later.first().from
        ?: return entry.withHistory(earlier + Review(event.date, event.grade, event.task) + later)
    val replayed = later.fold(listOf(Review(event.date, event.grade, event.task, base))) { done, review ->
        done + review.copy(from = nextLevel(done.last().from ?: base, done.last().grade))
    }
    val level = nextLevel(replayed.last().from ?: base, replayed.last().grade)
    val last = LocalDate.parse(replayed.last().date)
    return entry.copy(level = level, due = dueAfter(level, last, maxInterval(last))).withHistory(earlier + replayed)
}
