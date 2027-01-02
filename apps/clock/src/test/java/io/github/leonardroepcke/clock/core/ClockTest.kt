package io.github.leonardroepcke.clock.core

import io.github.leonardroepcke.clock.data.decodeState
import io.github.leonardroepcke.clock.data.encodeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ClockTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(text: String) = ZonedDateTime.parse("$text[Europe/Berlin]")

    @Test
    fun severalTimersRunIndependently() {
        val state = ClockState().addTimer("Tea", 180_000, 0).addTimer("Pasta", 600_000, 60_000)
        val paused = state.changeTimer(1) { it.pause(100_000) }
        assertEquals(listOf(80_000L, 460_000L), paused.timers.map { it.left(200_000) })
        assertEquals(listOf(660_000L), paused.upcoming(200_000, berlin).map { it.at })
    }

    @Test
    fun severalStopwatchesRunIndependently() {
        val state = ClockState().addStopwatch("Run", 0).addStopwatch("Set", 5_000)
        val paused = state.changeStopwatch(1) { it.pause(10_000) }
        assertEquals(listOf(10_000L, 15_000L), paused.stopwatches.map { it.elapsed(20_000) })
    }

    @Test
    fun aPausedTimerContinuesWhereItStopped() {
        val timer = Timer(1, "", 10_000).start(0).pause(4_000).start(50_000)
        assertEquals(6_000, timer.left(50_000))
        assertTrue(timer.ringing(56_000))
    }

    @Test
    fun extendingARingingTimerCountsFromNow() {
        val timer = Timer(1, "", 10_000).start(0).extend(60_000, 15_000)
        assertEquals(60_000, timer.left(15_000))
    }

    @Test
    fun lapsAreMeasuredFromTheLastLap() {
        val watch = Stopwatch(1, "").start(0).lap(3_000).lap(7_000)
        assertEquals(listOf(3_000L, 4_000L), watch.lapLengths())
    }

    @Test
    fun aPassedAlarmRingsTomorrow() {
        val alarm = Alarm(1, "", LocalTime.of(7, 0))
        assertEquals(at("2026-12-31T07:00+01:00"), alarm.next(at("2026-12-30T07:00+01:00")))
    }

    @Test
    fun aWeeklyAlarmFindsItsNextDay() {
        val alarm = Alarm(1, "", LocalTime.of(7, 0), setOf(DayOfWeek.WEDNESDAY))
        assertEquals(at("2027-01-06T07:00+01:00"), alarm.next(at("2026-12-30T08:00+01:00")))
    }

    @Test
    fun alarmsKeepTheirWallTimeAcrossSummerTime() {
        val alarm = Alarm(1, "", LocalTime.of(7, 0))
        assertEquals(at("2027-03-28T07:00+02:00"), alarm.next(at("2027-03-27T08:00+01:00")))
    }

    @Test
    fun aDisabledAlarmNeverRings() {
        val alarm = Alarm(1, "", LocalTime.of(7, 0)).afterRinging()
        assertNull(alarm.next(at("2026-12-30T06:00+01:00")))
    }

    @Test
    fun changingTheSystemTimeKeepsRemainingTimes() {
        val state = ClockState().addTimer("", 10_000, 0).addStopwatch("", 0).clockMoved(3_600_000)
        assertEquals(6_000, state.timers.single().left(3_604_000))
        assertEquals(4_000, state.stopwatches.single().elapsed(3_604_000))
    }

    @Test
    fun timesAreReadable() {
        assertEquals("00:01", countdownText(1))
        assertEquals("1:00:00", countdownText(3_600_000))
        assertEquals("01:02.34", stopwatchText(62_345))
    }


    @Test
    fun typedDigitsFillFromTheRight() {
        assertEquals(90_000, digitsToMillis("130"))
        assertEquals(3_600_000, digitsToMillis("10000"))
    }

    @Test
    fun anAlarmDueWhileATimerFiresStillRings() {
        val alarm = at("2026-12-31T07:00+01:00").toInstant().toEpochMilli()
        val state = ClockState().addAlarm(Alarm(0, "", LocalTime.of(7, 0))).addAlarm(Alarm(0, "", LocalTime.of(7, 1)))
        assertEquals(setOf(1L), state.dueAlarms(alarm - 10, alarm + 50, berlin))
        assertEquals(setOf(1L), state.dueAlarms(alarm, alarm + 50, berlin))
        assertEquals(emptySet<Long>(), state.dueAlarms(alarm - 10, alarm - 5, berlin))
        assertEquals(emptySet<Long>(), state.fire(setOf(1)).dueAlarms(alarm, alarm + 50, berlin))
    }

    @Test
    fun anAlarmDueWhileThePhoneStartsRingsLate() {
        val alarm = at("2026-12-31T07:00+01:00").toInstant().toEpochMilli()
        val state = ClockState().addAlarm(Alarm(0, "Wake up", LocalTime.of(7, 0)))
        assertEquals(setOf(1L), state.afterBoot(alarm, alarm + 60_000, berlin).ringingAlarms)
        assertEquals(state, state.afterBoot(alarm, alarm - 60_000, berlin))
        assertEquals(state, state.afterBoot(alarm, alarm + 3_600_000, berlin))
        assertEquals(state, state.afterBoot(0, alarm, berlin))
    }

    @Test
    fun aRestartEndsTheRingingFromBefore() {
        val state = ClockState().addAlarm(Alarm(0, "", LocalTime.of(7, 0))).fire(setOf(1))
        assertEquals(emptySet<Long>(), state.afterBoot(0, 1_000, berlin).ringingAlarms)
    }

    @Test
    fun snoozeSilencesEverythingAndRingsAgainLater() {
        val state = ClockState().addAlarm(Alarm(0, "Wake up", LocalTime.of(7, 0))).fire(setOf(1)).snooze(600_000, 5_000)
        assertTrue(state.ringingLabels(5_000).isEmpty())
        assertEquals(false, state.alarms.single().enabled)
        assertEquals(listOf("Wake up"), state.ringingLabels(605_000))
    }

    @Test
    fun theSavedStateIsReadBackUnchanged() {
        val state = ClockState()
            .addAlarm(Alarm(0, "Uni", LocalTime.of(7, 30), setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)))
            .addTimer("Tea", 180_000, 5)
            .addTimer("Paused", 60_000, 5).changeTimer(3) { it.pause(10) }
            .addStopwatch("Run", 7).changeStopwatch(4) { it.lap(100) }
            .fire(setOf(1))
        assertEquals(state, decodeState(encodeState(state)))
    }
}
