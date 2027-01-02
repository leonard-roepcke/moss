package io.github.leonardroepcke.clock.core

import io.github.leonardroepcke.moss.link.parseMossLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime

class RequestsTest {
    private fun request(text: String): Request? = parseMossLink(text)?.let(::requestOf)

    private fun alarm(text: String): Alarm = (request(text) as Request.NewAlarm).alarm

    @Test
    fun aTimerLinkFillsInTheForm() {
        assertEquals(Request.NewTimer("500", "Green tea"), request("moss://clock/timer?minutes=5&label=Green%20tea"))
        assertEquals(Request.NewTimer("13000", ""), request("moss://clock/timer?minutes=90"))
        assertEquals(Request.NewTimer("130", ""), request("moss://clock/timer?minutes=1.5"))
    }

    @Test
    fun oddTimerLengthsAreTamed() {
        listOf("", "?minutes=-5", "?minutes=soon", "?minutes=0").forEach { assertEquals(Request.NewTimer("", ""), request("moss://clock/timer$it")) }
        assertEquals(Request.NewTimer("995959", ""), request("moss://clock/timer?minutes=1e300"))
    }

    @Test
    fun anAlarmLinkFillsInTheForm() {
        assertEquals(Alarm(0, "Lecture", LocalTime.of(7, 30)), alarm("moss://clock/alarm?time=07:30&label=Lecture"))
        assertEquals(LocalTime.of(6, 5), alarm("moss://clock/alarm?time=6:05").time)
        assertEquals(LocalTime.of(7, 0), alarm("moss://clock/alarm?time=25:99").time)
    }

    @Test
    fun otherActionsOnlyOpenTheApp() = assertNull(request("moss://clock/delete?id=1"))

    @Test
    fun longLabelsAreCutToOneLine() {
        assertEquals("a b", (timerRequest(60, " a\n b ") as Request.NewTimer).label)
        assertEquals(100, (timerRequest(60, "x".repeat(5_000)) as Request.NewTimer).label.length)
    }

    @Test
    fun calendarDaysStartOnSunday() {
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.SATURDAY), calendarDays(listOf(1, 2, 7, 9)))
    }

    @Test
    fun typedDigitsMatchTheLength() {
        listOf(5L, 60L, 90L, 3_600L, 359_999L).forEach { assertEquals(it * 1000, digitsToMillis(secondsToDigits(it))) }
    }

    @Test
    fun focusLastsAtLeastAsLongAsTheTimer() = assertEquals(listOf(1L, 25L, 26L), listOf(1L, 1_500_000L, 1_500_001L).map(::wholeMinutes))
}
