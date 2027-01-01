package io.github.leonardroepcke.maps

import io.github.leonardroepcke.maps.core.Call
import io.github.leonardroepcke.maps.core.Fix
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Maneuver
import io.github.leonardroepcke.maps.core.Mode
import io.github.leonardroepcke.maps.core.Progress
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Spoken
import io.github.leonardroepcke.maps.core.Turn
import io.github.leonardroepcke.maps.core.TurnKind
import io.github.leonardroepcke.maps.core.follow
import io.github.leonardroepcke.maps.core.phraseFor
import io.github.leonardroepcke.maps.core.turnOf
import io.github.leonardroepcke.maps.data.decodeRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val STEP = 0.001

private fun maneuver(kind: TurnKind, start: Int, name: String) = Maneuver(
    Turn(kind, 90),
    name,
    name,
    "Turn right onto $name.",
    "Now $name",
    60.0,
    start,
)

private val corner = Route(
    listOf(LatLon(47.0, 9.0), LatLon(47.01, 9.0), LatLon(47.01, 9.015)),
    listOf(maneuver(TurnKind.START, 0, "North"), maneuver(TurnKind.TURN, 1, "East"), maneuver(TurnKind.ARRIVE, 2, "End")),
    Mode.CAR,
    Route.Source.PHONE,
)

private fun drive(points: List<LatLon>, start: Progress = Progress(), speed: Double = 10.0) =
    points.fold(start) { progress, point -> follow(corner, progress, Fix(point, 5.0, speed)) }

class FollowTest {
    @Test
    fun `follows the line to the end`() {
        val half = drive((0..5).map { LatLon(47.0 + it * STEP, 9.0) })
        assertEquals(556.0, half.along, 2.0)
        assertEquals(1, half.next)
        assertEquals(150.0, corner.secondsLeft(half.along), 1.0)
        val end = drive((6..10).map { LatLon(47.0 + it * STEP, 9.0) } + (1..15).map { LatLon(47.01, 9.0 + it * STEP) }, half)
        assertTrue(end.arrived)
    }

    @Test
    fun `leaving the route is noticed after three positions`() {
        val on = drive((0..5).map { LatLon(47.0 + it * STEP, 9.0) })
        val away = (1..3).map { LatLon(47.005, 9.0 + it * STEP) }
        assertFalse(drive(away.take(2), on).offRoute)
        assertTrue(drive(away, on).offRoute)
        assertEquals(0, drive(away.take(2) + LatLon(47.0055, 9.0), on).strayed)
    }

    @Test
    fun `driving back along the route counts as leaving it`() {
        val on = drive((0..5).map { LatLon(47.0 + it * STEP, 9.0) })
        assertTrue(drive((1..4).map { LatLon(47.005 - it * STEP, 9.0) }, on).offRoute)
        assertFalse(drive((1..4).map { LatLon(47.005 - it * STEP / 100, 9.0) }, on, 0.2).offRoute)
    }

    @Test
    fun `weak gps gets more room`() {
        val on = drive((0..5).map { LatLon(47.0 + it * STEP, 9.0) })
        val beside = LatLon(47.006, 9.0007)
        assertEquals(1, follow(corner, on, Fix(beside, 5.0, 10.0)).strayed)
        assertEquals(0, follow(corner, on, Fix(beside, 35.0, 10.0)).strayed)
    }

    @Test
    fun `a shortcut later on the route is accepted`() {
        val on = drive((0..5).map { LatLon(47.0 + it * STEP, 9.0) })
        val later = follow(corner, on, Fix(LatLon(47.01, 9.012), 5.0, 10.0))
        assertEquals(0, later.strayed)
        assertEquals(2, later.next)
    }

    @Test
    fun `speaks early, then at the turn, each once`() {
        val far = phraseFor(corner, Progress(along = 100.0), 14.0, Spoken(), false)
        assertNull(far)
        val early = phraseFor(corner, Progress(along = 800.0), 14.0, Spoken(), false)
        assertEquals("In 300 metres, turn right onto East.", early?.text)
        assertEquals("In 300 Metern: Turn right onto East.", phraseFor(corner, Progress(along = 800.0), 14.0, Spoken(), true)?.text)
        assertNull(phraseFor(corner, Progress(along = 820.0), 14.0, early!!.spoken, false))
        val now = phraseFor(corner, Progress(along = 1060.0), 14.0, early.spoken, false)
        assertEquals(Spoken(1, Call.NOW), now?.spoken)
        assertNull(phraseFor(corner, Progress(along = 1070.0), 14.0, now!!.spoken, false))
    }

    @Test
    fun `reads a valhalla answer and its errors`() {
        val text = """{"trip":{"legs":[{"shape":"_izlhA~rlgdF_{geC~ywl@_kwzCn`{nI","maneuvers":[
            {"type":2,"instruction":"Go","time":10.5,"begin_shape_index":0,"street_names":["A 1","B"]},
            {"type":26,"instruction":"Enter","time":3,"begin_shape_index":1,"roundabout_exit_count":2},
            {"type":4,"instruction":"Arrive","time":0,"begin_shape_index":2}]}]}}"""
        val route = decodeRoute(text, Mode.BIKE, Route.Source.PHONE)
        assertNotNull(route)
        assertEquals("A 1 / B", route!!.maneuvers[0].street)
        assertEquals(Turn(TurnKind.ROUNDABOUT, 0, 2), route.maneuvers[1].turn)
        assertEquals(13.5, route.seconds, 0.0)
        assertNull(decodeRoute("""{"error_code":442,"error":"No path"}""", Mode.CAR, Route.Source.PHONE))
    }

    @Test
    fun `turn icons lean to the right side`() {
        assertEquals(90, turnOf(10).angle)
        assertEquals(-90, turnOf(15).angle)
        assertEquals(TurnKind.ARRIVE, turnOf(5).kind)
        assertEquals(TurnKind.STRAIGHT, turnOf(8).kind)
    }
}
