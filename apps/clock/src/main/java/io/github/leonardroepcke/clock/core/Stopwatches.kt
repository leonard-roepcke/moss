package io.github.leonardroepcke.clock.core

data class Stopwatch(
    val id: Long,
    val label: String,
    val gatheredMillis: Long = 0,
    val startedAt: Long? = null,
    val laps: List<Long> = emptyList(),
) {
    val running: Boolean get() = startedAt != null

    fun elapsed(now: Long): Long = gatheredMillis + (startedAt?.let { now - it } ?: 0)
}

fun Stopwatch.start(now: Long): Stopwatch = if (running) this else copy(startedAt = now)

fun Stopwatch.pause(now: Long): Stopwatch = copy(gatheredMillis = elapsed(now), startedAt = null)

fun Stopwatch.lap(now: Long): Stopwatch = if (running) copy(laps = laps + elapsed(now)) else this

fun Stopwatch.reset(): Stopwatch = copy(gatheredMillis = 0, startedAt = null, laps = emptyList())

fun Stopwatch.lapLengths(): List<Long> = laps.zip(listOf(0L) + laps) { end, begin -> end - begin }
