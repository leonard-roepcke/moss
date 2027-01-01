package io.github.leonardroepcke.cpr.core

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

const val LONGEST_TONE_FRAMES = SAMPLE_RATE * 2 / 5
private const val SHORT_TONE_FRAMES = SAMPLE_RATE * 8 / 100

class Tones {
    private val samples = Sound.entries.map(::tone)

    fun of(sound: Sound): ShortArray = samples[sound.ordinal]
}

fun render(timeline: Timeline, tones: Tones, from: Long, count: Int): ShortArray {
    val mixed = IntArray(count)
    val end = from + count
    generateSequence(timeline.at(from - LONGEST_TONE_FRAMES)) { timeline.after(it) }.takeWhile { it.frame < end }.forEach { beat ->
        val tone = tones.of(beat.cue.sound)
        val first = maxOf(beat.frame, from)
        val last = minOf(beat.frame + tone.size, end)
        for (frame in first until last) mixed[(frame - from).toInt()] += tone[(frame - beat.frame).toInt()].toInt()
    }
    return ShortArray(count) { mixed[it].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort() }
}

private fun tone(sound: Sound): ShortArray = when (sound) {
    Sound.Tick -> tone(660, 0.75, SHORT_TONE_FRAMES)
    Sound.Accent -> tone(880, 0.9, SHORT_TONE_FRAMES)
    Sound.FirstOfLast -> tone(880, 0.86, SHORT_TONE_FRAMES)
    Sound.SecondOfLast -> tone(990, 0.86, SHORT_TONE_FRAMES)
    Sound.Last -> tone(1100, 0.86, SHORT_TONE_FRAMES)
    Sound.Breath -> tone(880, 0.95, LONGEST_TONE_FRAMES)
}

private fun tone(hertz: Int, peak: Double, length: Int): ShortArray = ShortArray(length) { i ->
    val attack = i / (SAMPLE_RATE * 0.005)
    val release = (length - i) / (SHORT_TONE_FRAMES * 0.9375)
    val loudness = peak * min(1.0, min(attack, release))
    (sin(2 * PI * hertz * i / SAMPLE_RATE) * loudness * Short.MAX_VALUE).toInt().toShort()
}
