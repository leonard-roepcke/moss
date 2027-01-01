package io.github.leonardroepcke.cpr.core

data class Segment(val mode: Mode, val start: Long)

data class Beat(val segment: Int, val mode: Mode, val cycle: Long, val index: Int, val cue: Cue, val frame: Long, val nextCycle: Long)

data class Totals(val compressions: Long = 0, val breaths: Long = 0, val cycles: Long = 0) {
    operator fun plus(other: Totals) = Totals(compressions + other.compressions, breaths + other.breaths, cycles + other.cycles)
}

data class Timeline(val segments: List<Segment>) {
    constructor(mode: Mode) : this(listOf(Segment(mode, 0)))

    val mode: Mode get() = segments.last().mode
}

fun Timeline.at(frame: Long): Beat {
    val wanted = frame.coerceAtLeast(0)
    val number = segments.indexOfLast { it.start <= wanted }
    val segment = segments[number]
    val pattern = patternOf(segment.mode)
    val passed = wanted - segment.start
    val cycle = generateSequence(passed * UNITS_PER_FRAME / pattern.length + 1) { it - 1 }.first { toFrame(it * pattern.length) <= passed }
    val index = pattern.cues.indexOfLast { toFrame(cycle * pattern.length + it.offset) <= passed }
    return beat(number, cycle, index)
}

fun Timeline.after(beat: Beat): Beat {
    val isLast = beat.index == patternOf(beat.mode).cues.lastIndex
    val next = if (isLast) beat(beat.segment, beat.cycle + 1, 0) else beat(beat.segment, beat.cycle, beat.index + 1)
    val end = segments.getOrNull(beat.segment + 1)?.start ?: Long.MAX_VALUE
    return if (next.frame < end) next else beat(beat.segment + 1, 0, 0)
}

fun Timeline.switchTo(mode: Mode, earliest: Long): Timeline {
    if (mode == this.mode) return this
    val lastStart = segments.last().start
    if (lastStart >= earliest) return Timeline(segments.dropLast(1) + Segment(mode, lastStart))
    val current = at(earliest)
    val nextBeat = if (current.cue.compression > 0) current.frame + toFrame(BEAT_UNITS) else earliest
    return Timeline(segments + Segment(mode, maxOf(nextBeat, earliest)))
}

fun Timeline.totals(frame: Long): Totals = segments.indices.filter { segments[it].start <= frame }.fold(Totals()) { sum, number ->
    val end = segments.getOrNull(number + 1)?.start ?: Long.MAX_VALUE
    sum + segmentTotals(at(minOf(frame, end - 1)))
}

fun Timeline.cycleNumber(beat: Beat): Long =
    segments.take(beat.segment).indices.sumOf { segmentTotals(at(segments[it + 1].start - 1)).cycles } + beat.cycle + 1

fun Timeline.compressionNumber(beat: Beat): Long =
    if (beat.mode.hasCycles) beat.cue.compression.toLong() else beat.cycle * beat.mode.compressions + beat.cue.compression

private fun segmentTotals(last: Beat): Totals {
    val done = patternOf(last.mode).cues.take(last.index + 1)
    return Totals(
        compressions = last.cycle * last.mode.compressions + done.count { it.compression > 0 },
        breaths = last.cycle * last.mode.breaths + done.count { it.breath > 0 },
        cycles = if (last.mode.hasCycles) last.cycle else 0,
    )
}

private fun Timeline.beat(number: Int, cycle: Long, index: Int): Beat {
    val segment = segments[number]
    val pattern = patternOf(segment.mode)
    val cue = pattern.cues[index]
    val start = cycle * pattern.length
    return Beat(number, segment.mode, cycle, index, cue, segment.start + toFrame(start + cue.offset), segment.start + toFrame(start + pattern.length))
}
