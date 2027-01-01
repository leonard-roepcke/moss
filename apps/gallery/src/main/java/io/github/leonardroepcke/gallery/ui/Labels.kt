package io.github.leonardroepcke.gallery.ui

import android.content.res.Resources
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.core.Grouping
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun LocalDate.text(pattern: String): String = format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))

fun sectionLabel(resources: Resources, day: Long, grouping: Grouping, today: LocalDate): String {
    val date = LocalDate.ofEpochDay(day)
    return when {
        grouping == Grouping.YEAR -> date.year.toString()
        grouping == Grouping.MONTH -> date.text("MMMM yyyy")
        date == today -> resources.getString(R.string.today)
        date == today.minusDays(1) -> resources.getString(R.string.yesterday)
        date.year == today.year -> date.text("EEE, d MMMM")
        else -> date.text("EEE, d MMMM yyyy")
    }
}

fun monthLabel(day: Long): String = LocalDate.ofEpochDay(day).text("MMM yyyy")

fun momentLabel(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault()))
