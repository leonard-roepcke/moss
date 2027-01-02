package io.github.leonardroepcke.moss.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MossLinkTest {
    @Test
    fun linksAreReadBackUnchanged() {
        val link = mossLink("notes", "new", "text" to "Käse & Brot = 100 %\n#1 + 1? 🌿", "folder" to "a/b")
        assertEquals(link, parseMossLink(link.toString()))
    }

    @Test
    fun missingValuesAreLeftOut() {
        assertEquals("moss://clock/timer?minutes=5", mossLink("clock", "timer", "minutes" to "5", "label" to null).toString())
        assertEquals("moss://weather/show", mossLink("weather", "show").toString())
    }

    @Test
    fun handWrittenLinksAreRead() {
        assertEquals(mossLink("clock", "alarm", "time" to "07:30", "label" to "Get up"), parseMossLink("moss://clock/alarm?time=07:30&label=Get+up"))
        assertEquals(mossLink("weather", "show"), parseMossLink("moss://weather/show/"))
        assertEquals("a=b", parseMossLink("moss://notes/new?text=a=b")?.get("text"))
    }

    @Test
    fun theFirstOfTwoEqualKeysCounts() = assertEquals("1", parseMossLink("moss://clock/timer?minutes=1&minutes=2")?.get("minutes"))

    @Test
    fun brokenLinksAreRefused() {
        val broken = listOf(
            null, "", "moss://", "moss://clock", "moss://clock/", "moss://clock/timer/now", "https://clock/timer", "moss:clock/timer",
            "moss://me@clock/timer", "moss://clock:80/timer", "moss://clock/../timer", "moss://clock/timer?label=%zz", "moss://clock/timer?label=%",
            "moss://notes/new?text=" + "a".repeat(200_000),
        )
        broken.forEach { assertNull(it?.take(60), parseMossLink(it)) }
    }

    @Test
    fun numbersAreFinite() {
        val link = mossLink("maps", "show", "lat" to "47.66", "lon" to "NaN", "label" to "here")
        assertEquals(listOf(47.66, null, null, null), listOf("lat", "lon", "label", "zoom").map(link::number))
    }

    @Test
    fun linksCannotBeBuiltForOddTargets() {
        assertThrows(IllegalArgumentException::class.java) { mossLink("clock/timer?x=", "timer") }
    }
}
