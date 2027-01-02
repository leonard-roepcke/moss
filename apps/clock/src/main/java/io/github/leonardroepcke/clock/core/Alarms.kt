package io.github.leonardroepcke.clock.core

import java.io.Serializable
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

data class Alarm(
    val id: Long,
    val label: String,
    val time: LocalTime,
    val days: Set<DayOfWeek> = emptySet(),
    val enabled: Boolean = true,
) : Serializable

fun Alarm.next(now: ZonedDateTime): ZonedDateTime? {
    if (!enabled) return null
    return (0L..7L).asSequence()
        .map { now.toLocalDate().plusDays(it).atTime(time).atZone(now.zone) }
        .firstOrNull { it.isAfter(now) && (days.isEmpty() || it.dayOfWeek in days) }
}

fun Alarm.afterRinging(): Alarm = if (days.isEmpty()) copy(enabled = false) else this
