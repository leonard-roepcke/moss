package io.github.leonardroepcke.clock.data

import io.github.leonardroepcke.clock.core.Alarm
import io.github.leonardroepcke.clock.core.ClockState
import io.github.leonardroepcke.clock.core.Stopwatch
import io.github.leonardroepcke.clock.core.Timer
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalTime

fun encodeState(state: ClockState): String = JSONObject()
    .put("nextId", state.nextId)
    .put("ringing", JSONArray(state.ringingAlarms))
    .put("alarms", JSONArray(state.alarms.map(::encodeAlarm)))
    .put("timers", JSONArray(state.timers.map(::encodeTimer)))
    .put("stopwatches", JSONArray(state.stopwatches.map(::encodeStopwatch)))
    .toString()

fun decodeState(text: String): ClockState = JSONObject(text).let { root ->
    ClockState(
        alarms = root.objects("alarms").map(::decodeAlarm),
        timers = root.objects("timers").map(::decodeTimer),
        stopwatches = root.objects("stopwatches").map(::decodeStopwatch),
        ringingAlarms = root.numbers("ringing").toSet(),
        nextId = root.getLong("nextId"),
    )
}

private fun JSONObject.objects(name: String): List<JSONObject> = getJSONArray(name).let { list -> List(list.length(), list::getJSONObject) }

private fun JSONObject.numbers(name: String): List<Long> = getJSONArray(name).let { list -> List(list.length(), list::getLong) }

private fun JSONObject.maybeLong(name: String): Long? = if (has(name)) getLong(name) else null

private fun encodeAlarm(alarm: Alarm) = JSONObject()
    .put("id", alarm.id)
    .put("label", alarm.label)
    .put("time", alarm.time.toString())
    .put("days", JSONArray(alarm.days.map { it.value }))
    .put("enabled", alarm.enabled)

private fun decodeAlarm(row: JSONObject) = Alarm(
    id = row.getLong("id"),
    label = row.getString("label"),
    time = LocalTime.parse(row.getString("time")),
    days = row.numbers("days").map { DayOfWeek.of(it.toInt()) }.toSet(),
    enabled = row.getBoolean("enabled"),
)

private fun encodeTimer(timer: Timer) = JSONObject()
    .put("id", timer.id)
    .put("label", timer.label)
    .put("length", timer.lengthMillis)
    .put("left", timer.leftMillis)
    .putOpt("endsAt", timer.endsAt)

private fun decodeTimer(row: JSONObject) =
    Timer(row.getLong("id"), row.getString("label"), row.getLong("length"), row.getLong("left"), row.maybeLong("endsAt"))

private fun encodeStopwatch(watch: Stopwatch) = JSONObject()
    .put("id", watch.id)
    .put("label", watch.label)
    .put("gathered", watch.gatheredMillis)
    .putOpt("startedAt", watch.startedAt)
    .put("laps", JSONArray(watch.laps))

private fun decodeStopwatch(row: JSONObject) =
    Stopwatch(row.getLong("id"), row.getString("label"), row.getLong("gathered"), row.maybeLong("startedAt"), row.numbers("laps"))
