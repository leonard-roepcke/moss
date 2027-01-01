package io.github.leonardroepcke.gallery.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Grouping { DAY, MONTH, YEAR }

class Sections(val counts: IntArray, val days: LongArray)

fun Media.day(zone: ZoneId): Long = Instant.ofEpochMilli(taken).atZone(zone).toLocalDate().toEpochDay()

fun daysOf(items: List<Media>, zone: ZoneId): LongArray = LongArray(items.size) { items[it].day(zone) }

private fun sectionKey(day: Long, grouping: Grouping): Long {
    if (grouping == Grouping.DAY) return day
    val date = LocalDate.ofEpochDay(day)
    return if (grouping == Grouping.YEAR) date.year.toLong() else date.year * 12L + date.monthValue
}

fun sectionsOf(days: LongArray, grouping: Grouping): Sections {
    val counts = ArrayList<Int>()
    val firsts = ArrayList<Long>()
    var lastDay = Long.MIN_VALUE
    var lastKey = Long.MIN_VALUE
    days.forEach { day ->
        val key = if (day == lastDay) lastKey else sectionKey(day, grouping)
        if (counts.isEmpty() || key != lastKey) {
            counts += 0
            firsts += day
        }
        counts[counts.lastIndex] += 1
        lastDay = day
        lastKey = key
    }
    return Sections(counts.toIntArray(), firsts.toLongArray())
}
