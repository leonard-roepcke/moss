package io.github.leonardroepcke.cpr.core

data class Session(val startedAt: Long, val startedNanos: Long, val timeline: Timeline)

data class Step(val atMillis: Long, val mode: Mode)

data class SessionRecord(val startedAt: Long, val millis: Long, val totals: Totals, val steps: List<Step>, val finished: Boolean)

fun Session.record(nowNanos: Long, heardFrame: Long, finished: Boolean) = SessionRecord(
    startedAt = startedAt,
    millis = (nowNanos - startedNanos).coerceAtLeast(0) / 1_000_000,
    totals = timeline.totals(heardFrame),
    steps = timeline.segments.filter { it.start <= heardFrame }.map { Step(it.start * 1000 / SAMPLE_RATE, it.mode) },
    finished = finished,
)

fun List<SessionRecord>.with(record: SessionRecord): List<SessionRecord> =
    (filter { it.startedAt != record.startedAt } + record).sortedByDescending { it.startedAt }

fun durationText(millis: Long): String {
    val seconds = millis / 1000
    val short = "%02d:%02d".format(seconds / 60 % 60, seconds % 60)
    return if (seconds >= 3600) "${seconds / 3600}:$short" else short
}

fun secondsLeft(beat: Beat, heardFrame: Long): Long = ((beat.nextCycle - heardFrame + SAMPLE_RATE - 1) / SAMPLE_RATE).coerceAtLeast(1)
