package io.github.leonardroepcke.notes.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

fun shortDate(time: Long, now: Long, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String {
    val moment = Instant.ofEpochMilli(time).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = moment.toLocalDate()
    return when {
        day == today -> moment.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        day.isAfter(today.minusDays(6)) -> moment.format(DateTimeFormatter.ofPattern("EEEE", locale))
        day.year == today.year -> moment.format(DateTimeFormatter.ofPattern("d MMM", locale))
        else -> moment.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
    }
}
