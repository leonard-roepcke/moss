package io.github.leonardroepcke.cpr.core

const val SAMPLE_RATE = 48_000
const val BEATS_PER_MINUTE = 110
const val UNITS_PER_FRAME = 11L
const val BEAT_UNITS = SAMPLE_RATE * 60L * UNITS_PER_FRAME / BEATS_PER_MINUTE
const val PAUSE_UNITS = 5L * SAMPLE_RATE * UNITS_PER_FRAME
private const val BREATH_GAP_UNITS = 2L * SAMPLE_RATE * UNITS_PER_FRAME
private const val ACCENT_EVERY = 5

enum class Mode(val key: String, val compressions: Int, val breaths: Int, val pauses: Boolean) {
    Metronome("metronome", ACCENT_EVERY, 0, false),
    ThirtyTwo("30:2", 30, 2, true),
    FifteenTwo("15:2", 15, 2, true),
    TenOne("10:1", 10, 1, false),
    ;

    val hasCycles: Boolean get() = breaths > 0
}

fun modeOf(key: String?): Mode = Mode.entries.find { it.key == key } ?: Mode.Metronome

enum class Sound { Tick, Accent, FirstOfLast, SecondOfLast, Last, Breath }

val Sound.isNearBreath: Boolean get() = this == Sound.FirstOfLast || this == Sound.SecondOfLast || this == Sound.Last

data class Cue(val sound: Sound, val offset: Long, val compression: Int, val breath: Int)

data class Pattern(val cues: List<Cue>, val length: Long)

private val patterns = Mode.entries.associateWith(::buildPattern)

fun patternOf(mode: Mode): Pattern = patterns.getValue(mode)

fun toFrame(units: Long): Long = (units + UNITS_PER_FRAME / 2) / UNITS_PER_FRAME

private fun buildPattern(mode: Mode): Pattern {
    val beats = (1..mode.compressions).map { number ->
        val sound = soundOf(mode, number)
        Cue(sound, (number - 1) * BEAT_UNITS, number, if (sound == Sound.Breath) 1 else 0)
    }
    if (!mode.pauses) return Pattern(beats, mode.compressions * BEAT_UNITS)
    val last = beats.last().offset
    val breaths = (1..mode.breaths).map { number -> Cue(Sound.Breath, last + BEAT_UNITS + (number - 1) * BREATH_GAP_UNITS, 0, number) }
    return Pattern(beats + breaths, last + PAUSE_UNITS)
}

private fun soundOf(mode: Mode, number: Int): Sound = when {
    !mode.hasCycles -> if (number == mode.compressions) Sound.Accent else Sound.Tick
    number == mode.compressions - 2 -> Sound.FirstOfLast
    number == mode.compressions - 1 -> Sound.SecondOfLast
    number == mode.compressions -> if (mode.pauses) Sound.Last else Sound.Breath
    else -> Sound.Tick
}
