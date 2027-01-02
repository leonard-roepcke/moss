package io.github.leonardroepcke.clock.core

import java.time.Instant
import java.time.ZoneId

private const val LONGEST_DELAY_MILLIS = 15 * 60_000L

data class ClockState(
    val alarms: List<Alarm> = emptyList(),
    val timers: List<Timer> = emptyList(),
    val stopwatches: List<Stopwatch> = emptyList(),
    val ringingAlarms: Set<Long> = emptySet(),
    val nextId: Long = 1,
)

sealed interface Ring {
    val at: Long

    data class OfAlarm(val alarm: Alarm, override val at: Long) : Ring

    data class OfTimer(val timer: Timer, override val at: Long) : Ring
}

fun ClockState.addTimer(label: String, lengthMillis: Long, now: Long): ClockState =
    copy(timers = timers + Timer(nextId, label, lengthMillis).start(now), nextId = nextId + 1)

fun ClockState.addStopwatch(label: String, now: Long): ClockState =
    copy(stopwatches = stopwatches + Stopwatch(nextId, label).start(now), nextId = nextId + 1)

fun ClockState.addAlarm(alarm: Alarm): ClockState = copy(alarms = alarms + alarm.copy(id = nextId), nextId = nextId + 1)

fun ClockState.changeTimer(id: Long, change: (Timer) -> Timer): ClockState =
    copy(timers = timers.map { if (it.id == id) change(it) else it })

fun ClockState.changeStopwatch(id: Long, change: (Stopwatch) -> Stopwatch): ClockState =
    copy(stopwatches = stopwatches.map { if (it.id == id) change(it) else it })

fun ClockState.changeAlarm(id: Long, change: (Alarm) -> Alarm): ClockState =
    copy(alarms = alarms.map { if (it.id == id) change(it) else it })

fun ClockState.remove(id: Long): ClockState = copy(
    alarms = alarms.filter { it.id != id },
    timers = timers.filter { it.id != id },
    stopwatches = stopwatches.filter { it.id != id },
    ringingAlarms = ringingAlarms - id,
)

fun ClockState.upcoming(now: Long, zone: ZoneId): List<Ring> {
    val today = Instant.ofEpochMilli(now).atZone(zone)
    val alarmRings = alarms.mapNotNull { alarm -> alarm.next(today)?.let { Ring.OfAlarm(alarm, it.toInstant().toEpochMilli()) } }
    val timerRings = timers.mapNotNull { timer -> timer.endsAt?.let { Ring.OfTimer(timer, it) } }
    return (alarmRings + timerRings).sortedBy { it.at }
}

fun ClockState.clockMoved(byMillis: Long): ClockState = copy(
    timers = timers.map { timer -> timer.copy(endsAt = timer.endsAt?.plus(byMillis)) },
    stopwatches = stopwatches.map { watch -> watch.copy(startedAt = watch.startedAt?.plus(byMillis)) },
)

fun ClockState.dueAlarms(since: Long, now: Long, zone: ZoneId): Set<Long> {
    val before = Instant.ofEpochMilli(since - 1).atZone(zone)
    val end = Instant.ofEpochMilli(now).atZone(zone)
    return alarms.filter { alarm -> alarm.next(before)?.isAfter(end) == false }.map { it.id }.toSet()
}

fun ClockState.afterBoot(planned: Long, now: Long, zone: ZoneId): ClockState {
    val missed = if (now - planned in 0..LONGEST_DELAY_MILLIS) dueAlarms(planned, now, zone) else emptySet()
    return copy(ringingAlarms = emptySet()).fire(missed)
}

fun ClockState.fire(alarmIds: Set<Long>): ClockState = copy(
    alarms = alarms.map { if (it.id in alarmIds) it.afterRinging() else it },
    ringingAlarms = ringingAlarms + alarmIds.filter { id -> alarms.any { it.id == id } },
)

fun ClockState.ringingLabels(now: Long): List<String> =
    alarms.filter { it.id in ringingAlarms }.map { it.label.ifBlank { "Alarm" } } +
        timers.filter { it.ringing(now) }.map { it.label.ifBlank { "Timer" } }

fun ClockState.silence(now: Long): ClockState = copy(
    ringingAlarms = emptySet(),
    timers = timers.map { if (it.ringing(now)) it.reset() else it },
)

fun ClockState.snooze(lengthMillis: Long, now: Long): ClockState =
    ringingLabels(now).fold(silence(now)) { state, label -> state.addTimer(label, lengthMillis, now) }
