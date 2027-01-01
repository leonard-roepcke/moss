package io.github.leonardroepcke.gallery.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

data class Query(val year: Int? = null, val month: Int? = null, val day: Int? = null, val words: List<String> = emptyList()) {
    val empty: Boolean get() = this == Query()
    val dated: Boolean get() = year != null || month != null || day != null
}

private val monthNames: Map<String, Int> = Month.entries.flatMap { month ->
    listOf(Locale.ENGLISH, Locale.GERMAN).flatMap { locale ->
        listOf(TextStyle.FULL, TextStyle.FULL_STANDALONE).map { month.getDisplayName(it, locale).lowercase() to month.value }
    }
}.toMap()

private val exactDate = Regex("""(\d{1,2})[./](\d{1,2})[./](\d{4})""")
private val isoDate = Regex("""(\d{4})-(\d{1,2})(?:-(\d{1,2}))?""")
private val videoWords = setOf("video", "videos")

private fun monthOf(word: String): Int? {
    if (word in monthNames || word.length < 3) return monthNames[word]
    return monthNames.entries.filter { it.key.startsWith(word) }.map { it.value }.distinct().singleOrNull()
}

private fun Query.on(date: LocalDate) = copy(year = date.year, month = date.monthValue, day = date.dayOfMonth)

private fun Query.with(word: String, today: LocalDate): Query {
    exactDate.matchEntire(word)?.destructured?.let { (day, month, year) ->
        return copy(year = year.toInt(), month = month.toInt(), day = day.toInt())
    }
    isoDate.matchEntire(word)?.groupValues?.let { return copy(year = it[1].toInt(), month = it[2].toInt(), day = it[3].toIntOrNull()) }
    val number = word.trimEnd('.').toIntOrNull()
    return when {
        word == "today" || word == "heute" -> on(today)
        word == "yesterday" || word == "gestern" -> on(today.minusDays(1))
        number != null && number in 1900..2200 -> copy(year = number)
        number != null && number in 1..31 && word.length <= 3 -> copy(day = number)
        else -> monthOf(word)?.let { copy(month = it) } ?: copy(words = words + word)
    }
}

fun parseQuery(text: String, today: LocalDate): Query {
    val parsed = text.lowercase().split(' ', ',').filter { it.isNotBlank() }.fold(Query()) { query, word -> query.with(word, today) }
    val loneDay = parsed.day != null && parsed.month == null
    return if (loneDay) parsed.copy(day = null, words = parsed.words + parsed.day.toString()) else parsed
}

private fun Media.describedBy(word: String): Boolean =
    word in folder.lowercase() || word in name.lowercase() || video && word in videoWords

private fun Query.matches(date: LocalDate): Boolean =
    (year == null || date.year == year) && (month == null || date.monthValue == month) && (day == null || date.dayOfMonth == day)

fun search(text: String, media: List<Media>, library: Library, today: LocalDate, zone: ZoneId): List<Media> {
    val query = parseQuery(text, today)
    if (query.empty) return emptyList()
    val plain = text.trim().lowercase()
    val named = library.albums.filter { it.name.lowercase().contains(plain) }.flatMapTo(HashSet()) { it.photos }
    val albumsByWord = query.words.associateWith { word ->
        library.albums.filter { word in it.name.lowercase() }.flatMapTo(HashSet()) { it.photos }
    }
    return media.filter { item ->
        item.id in named || (!query.dated || query.matches(dateOf(item, zone))) && query.words.all { word ->
            item.id in albumsByWord.getValue(word) || item.describedBy(word)
        }
    }
}

private fun dateOf(item: Media, zone: ZoneId): LocalDate = try {
    LocalDate.ofEpochDay(item.day(zone))
} catch (_: DateTimeException) {
    LocalDate.EPOCH
}
