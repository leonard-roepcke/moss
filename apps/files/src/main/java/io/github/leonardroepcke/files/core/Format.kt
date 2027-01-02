package io.github.leonardroepcke.files.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val units = listOf("KB", "MB", "GB", "TB")

fun formatSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
    if (bytes < 1000) return "$bytes B"
    var value = bytes / 1000.0
    var unit = 0
    while (value >= 999.5 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    val pattern = if (value < 9.95) "%.1f %s" else "%.0f %s"
    return pattern.format(locale, value, units[unit])
}

fun formatDate(millis: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    val pattern = when {
        time.toLocalDate() == today -> "HH:mm"
        time.year == today.year -> "d MMM"
        else -> "d MMM yyyy"
    }
    return DateTimeFormatter.ofPattern(pattern, locale).format(time)
}
