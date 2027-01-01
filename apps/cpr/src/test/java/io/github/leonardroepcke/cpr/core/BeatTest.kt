package io.github.leonardroepcke.cpr.core

import io.github.leonardroepcke.cpr.data.decodeRecords
import io.github.leonardroepcke.cpr.data.encodeRecords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val CHUNK = 480
private const val TEN_MINUTES = SAMPLE_RATE * 600
private const val SILENCE_BEFORE_TONE = SAMPLE_RATE / 10
private const val BEAT_FRAMES = SAMPLE_RATE * 60.0 / 110

class BeatTest {
    private val tones = Tones()

    private fun play(timeline: Timeline, frames: Int): ShortArray {
        val result = ShortArray(frames)
        for (from in 0 until frames step CHUNK) {
            val size = minOf(CHUNK, frames - from)
            render(timeline, tones, from.toLong(), size).copyInto(result, from)
        }
        return result
    }

    private fun onsets(samples: ShortArray): List<Int> {
        val found = mutableListOf<Int>()
        var silent = SILENCE_BEFORE_TONE
        samples.forEachIndexed { i, sample ->
            if (sample != 0.toShort() && silent >= SILENCE_BEFORE_TONE) found += i
            silent = if (sample == 0.toShort()) silent + 1 else 0
        }
        return found
    }

    private fun pitch(samples: ShortArray, onset: Int): Double {
        val crossings = (onset + 1 until onset + SAMPLE_RATE * 7 / 100).count { (samples[it - 1] < 0) != (samples[it] < 0) }
        return crossings / 2.0 / 0.07
    }

    private fun assertNoDrift(expected: List<Double>, found: List<Int>) {
        assertEquals(expected.size, found.size)
        val worst = expected.indices.maxOf { abs(found[it] - found[0] - expected[it]) }
        assertTrue("worst error is $worst frames", worst <= 1.0)
    }

    @Test
    fun metronomeHasNoDriftInTenMinutes() {
        assertNoDrift(List(1100) { it * BEAT_FRAMES }, onsets(play(Timeline(Mode.Metronome), TEN_MINUTES)))
    }

    @Test
    fun breathWhileBeatContinuesHasNoDriftInTenMinutes() {
        assertNoDrift(List(1100) { it * BEAT_FRAMES }, onsets(play(Timeline(Mode.TenOne), TEN_MINUTES)))
    }

    @Test
    fun cyclesWithPauseHaveNoDriftInTenMinutes() {
        listOf(Mode.ThirtyTwo, Mode.FifteenTwo).forEach { mode ->
            val last = (mode.compressions - 1) * BEAT_FRAMES
            val offsets = List(mode.compressions) { it * BEAT_FRAMES } + listOf(last + BEAT_FRAMES, last + BEAT_FRAMES + 2 * SAMPLE_RATE)
            val length = last + 5 * SAMPLE_RATE
            val expected = (0..100).flatMap { cycle -> offsets.map { cycle * length + it } }.filter { it < TEN_MINUTES - 1 }
            assertNoDrift(expected, onsets(play(Timeline(mode), TEN_MINUTES)))
        }
    }

    @Test
    fun soundsDifferByPitchAndLength() {
        val samples = play(Timeline(Mode.FifteenTwo), SAMPLE_RATE * 15)
        val starts = onsets(samples)
        val pitches = starts.take(17).map { pitch(samples, it) }
        val expected = List(12) { 660.0 } + listOf(880.0, 990.0, 1100.0, 880.0, 880.0)
        expected.zip(pitches).forEach { (wanted, found) -> assertEquals(wanted, found, 10.0) }
        val quietAt = SAMPLE_RATE * 9 / 100
        assertTrue(samples.slice(starts[14] + quietAt until starts[14] + quietAt + 500).all { it == 0.toShort() })
        assertTrue(samples.slice(starts[15] + quietAt until starts[15] + quietAt + 500).any { it > 10_000 })
    }

    @Test
    fun everyFifthMetronomeBeatIsHigher() {
        val samples = play(Timeline(Mode.Metronome), SAMPLE_RATE * 6)
        val pitches = onsets(samples).take(10).map { pitch(samples, it) }
        pitches.forEachIndexed { i, found -> assertEquals(if (i % 5 == 4) 880.0 else 660.0, found, 10.0) }
    }

    @Test
    fun lookupAgreesWithWalkingInEveryMode() = Mode.entries.forEach { mode ->
        val timeline = Timeline(mode)
        generateSequence(timeline.at(0)) { timeline.after(it) }.take(500).forEach { beat ->
            assertEquals(beat, timeline.at(beat.frame))
            assertEquals(beat, timeline.at(timeline.after(beat).frame - 1))
        }
    }

    @Test
    fun metronomeCountsOnAndCyclesRestart() {
        val steady = Timeline(Mode.Metronome)
        assertEquals(12, steady.compressionNumber(steady.at((11 * BEAT_FRAMES + 5).toLong())))
        val cycles = Timeline(Mode.TenOne)
        val second = cycles.at((11 * BEAT_FRAMES + 5).toLong())
        assertEquals(2, cycles.compressionNumber(second))
        assertEquals(2, cycles.cycleNumber(second))
    }

    @Test
    fun pauseCountsDownFromFive() {
        val timeline = Timeline(Mode.ThirtyTwo)
        val breath = generateSequence(timeline.at(0)) { timeline.after(it) }.first { it.cue.breath == 1 }
        val shown = (0..4).map { secondsLeft(breath, breath.nextCycle - 5 * SAMPLE_RATE + it * SAMPLE_RATE + 1) }
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), shown)
    }

    @Test
    fun changingModeKeepsTheRhythm() {
        val changed = Timeline(Mode.Metronome).switchTo(Mode.ThirtyTwo, SAMPLE_RATE * 10L)
        val starts = onsets(play(changed, SAMPLE_RATE * 20))
        starts.zipWithNext().forEach { (first, second) -> assertEquals(BEAT_FRAMES, (second - first).toDouble(), 2.0) }
        assertEquals(19 * BEAT_FRAMES, changed.segments[1].start.toDouble(), 1.0)
        assertEquals(1, changed.at(changed.segments[1].start).cue.compression)
    }

    @Test
    fun changingModeInThePauseStartsCompressionsAtOnce() {
        val timeline = Timeline(Mode.FifteenTwo)
        val breath = generateSequence(timeline.at(0)) { timeline.after(it) }.first { it.cue.breath == 1 }
        val earliest = breath.frame + 1000
        val changed = timeline.switchTo(Mode.Metronome, earliest)
        assertEquals(earliest, changed.segments.last().start)
        assertEquals(Totals(16, 1, 0), changed.totals(earliest))
    }

    @Test
    fun choosingSeveralModesBeforeTheNextBeatKeepsOnlyTheLast() {
        val changed = Timeline(Mode.Metronome).switchTo(Mode.ThirtyTwo, 100_000).switchTo(Mode.TenOne, 100_100)
        assertEquals(listOf(Mode.Metronome, Mode.TenOne), changed.segments.map { it.mode })
    }

    @Test
    fun totalsCountBeatsBreathsAndCompletedCycles() {
        val timeline = Timeline(Mode.ThirtyTwo)
        val secondCycle = timeline.at(0).nextCycle
        assertEquals(Totals(30, 2, 0), timeline.totals(secondCycle - 1))
        assertEquals(Totals(31, 2, 1), timeline.totals(secondCycle))
    }

    @Test
    fun protocolSurvivesSaving() {
        val timeline = Timeline(Mode.Metronome).switchTo(Mode.ThirtyTwo, SAMPLE_RATE * 10L)
        val record = Session(1000, 0, timeline).record(65_000_000_000, SAMPLE_RATE * 65L, true)
        assertEquals(65_000, record.millis)
        assertEquals(listOf(Mode.Metronome, Mode.ThirtyTwo), record.steps.map { it.mode })
        assertEquals(listOf(record), decodeRecords(encodeRecords(listOf(record))))
        assertEquals(1, listOf(record).with(record.copy(millis = 70_000)).size)
    }

    @Test
    fun longSessionsShowHours() {
        assertEquals("01:05", durationText(65_000))
        assertEquals("1:00:05", durationText(3_605_000))
    }
}
