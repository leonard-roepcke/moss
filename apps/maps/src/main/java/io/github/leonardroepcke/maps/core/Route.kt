package io.github.leonardroepcke.maps.core

enum class Mode(val costing: String) { CAR("auto"), BIKE("bicycle"), FOOT("pedestrian") }

data class Spot(val name: String, val detail: String, val point: LatLon, val pinId: Long? = null)

enum class TurnKind { START, STRAIGHT, TURN, ROUNDABOUT, FERRY, ARRIVE }

data class Turn(val kind: TurnKind, val angle: Int = 0, val exit: Int = 0)

data class Maneuver(
    val turn: Turn,
    val instruction: String,
    val street: String,
    val alert: String,
    val now: String,
    val seconds: Double,
    val startIndex: Int,
)

data class Route(val points: List<LatLon>, val maneuvers: List<Maneuver>, val mode: Mode, val source: Source) {
    enum class Source { PHONE, INTERNET }

    val along: DoubleArray = DoubleArray(points.size).also { sums ->
        for (i in 1 until points.size) sums[i] = sums[i - 1] + metersBetween(points[i - 1], points[i])
    }
    val meters: Double get() = along.lastOrNull() ?: 0.0
    val seconds: Double = maneuvers.sumOf { it.seconds }

    fun startOf(maneuver: Int): Double = maneuvers.getOrNull(maneuver)?.let { along[it.startIndex] } ?: meters

    fun pointAt(distance: Double): LatLon {
        val segment = segmentAt(distance)
        val length = along[segment + 1] - along[segment]
        val share = if (length == 0.0) 0.0 else ((distance - along[segment]) / length).coerceIn(0.0, 1.0)
        return between(points[segment], points[segment + 1], share)
    }

    fun bearingAt(distance: Double): Double {
        val ahead = pointAt((distance + 4).coerceAtMost(meters))
        val behind = pointAt((distance - 4).coerceAtLeast(0.0))
        return bearing(behind, ahead)
    }

    fun segmentAt(distance: Double): Int {
        val found = along.binarySearch(distance)
        val index = if (found >= 0) found else -found - 2
        return index.coerceIn(0, points.size - 2)
    }

    fun secondsLeft(distance: Double): Double {
        val current = maneuvers.indexOfLast { along[it.startIndex] <= distance }.coerceAtLeast(0)
        val start = startOf(current)
        val length = startOf(current + 1) - start
        val share = if (length <= 0) 0.0 else ((distance - start) / length).coerceIn(0.0, 1.0)
        return maneuvers.drop(current + 1).sumOf { it.seconds } + (maneuvers.getOrNull(current)?.seconds ?: 0.0) * (1 - share)
    }
}

fun turnOf(type: Int, exit: Int = 0): Turn = when (type) {
    in 1..3 -> Turn(TurnKind.START)
    in 4..6 -> Turn(TurnKind.ARRIVE)
    9, 18, 20, 23, 37 -> Turn(TurnKind.TURN, 45)
    10 -> Turn(TurnKind.TURN, 90)
    11 -> Turn(TurnKind.TURN, 135)
    12 -> Turn(TurnKind.TURN, 180)
    13 -> Turn(TurnKind.TURN, -180)
    14 -> Turn(TurnKind.TURN, -135)
    15 -> Turn(TurnKind.TURN, -90)
    16, 19, 21, 24, 38 -> Turn(TurnKind.TURN, -45)
    26, 27 -> Turn(TurnKind.ROUNDABOUT, 0, exit)
    28, 29 -> Turn(TurnKind.FERRY)
    else -> Turn(TurnKind.STRAIGHT)
}
