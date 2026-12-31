package io.github.leonardroepcke.clock.core

import io.github.leonardroepcke.moss.link.MossLink
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalTime

private const val LONGEST_LABEL = 100
private const val LONGEST_TIMER_SECONDS = 99 * 3600L + 59 * 60 + 59

sealed interface Request {
    data object Timers : Request

    data object Alarms : Request

    data class NewTimer(val digits: String, val label: String) : Request

    data class NewAlarm(val alarm: Alarm) : Request
}

fun requestOf(link: MossLink): Request? = when (link.action) {
    "timer" -> timerRequest(link.number("minutes")?.let { (it * 60).toLong() }, link["label"])
    "alarm" -> alarmRequest(link["time"]?.let(::readTime), emptySet(), link["label"])
    else -> null
}

fun timerRequest(seconds: Long?, label: String?): Request {
    val digits = seconds?.takeIf { it > 0 }?.let { secondsToDigits(it.coerceAtMost(LONGEST_TIMER_SECONDS)) }.orEmpty()
    return Request.NewTimer(digits, tidyLabel(label))
}

fun alarmRequest(time: LocalTime?, days: Set<DayOfWeek>, label: String?): Request =
    Request.NewAlarm(Alarm(0, tidyLabel(label), time ?: LocalTime.of(7, 0), days))

fun timeOf(hour: Int, minute: Int): LocalTime? = if (hour in 0..23 && minute in 0..59) LocalTime.of(hour, minute) else null

fun calendarDays(days: List<Int>): Set<DayOfWeek> = days.filter { it in 1..7 }.map { DayOfWeek.of((it + 5) % 7 + 1) }.toSet()

private fun readTime(text: String): LocalTime? = try {
    LocalTime.parse(text.trim().padStart(5, '0')).withSecond(0).withNano(0)
} catch (_: DateTimeException) {
    null
}

private fun tidyLabel(label: String?): String = label.orEmpty().replace(Regex("\\s+"), " ").trim().take(LONGEST_LABEL)
