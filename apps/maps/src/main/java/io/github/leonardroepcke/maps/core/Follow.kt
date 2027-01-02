package io.github.leonardroepcke.maps.core

private const val STRAYS_BEFORE_REROUTE = 3
private const val ARRIVAL_METERS = 25.0
private const val HEADING_STEP_METERS = 6.0

data class Fix(val point: LatLon, val accuracy: Double = 5.0, val speed: Double = 0.0)

data class Progress(
    val along: Double = 0.0,
    val offset: Double = 0.0,
    val strayed: Int = 0,
    val next: Int = 1,
    val arrived: Boolean = false,
    val heading: Double? = null,
    val anchor: LatLon? = null,
) {
    val offRoute: Boolean get() = strayed >= STRAYS_BEFORE_REROUTE
}

private data class Match(val along: Double, val offset: Double)

private fun tolerance(mode: Mode, accuracy: Double): Double =
    (if (mode == Mode.CAR) 35.0 else 25.0) + (accuracy - 5).coerceIn(0.0, 30.0)

private fun nearest(route: Route, point: LatLon, range: ClosedFloatingPointRange<Double>): Match {
    val segments = route.segmentAt(range.start.coerceIn(0.0, route.meters))..route.segmentAt(range.endInclusive.coerceIn(0.0, route.meters))
    return segments.map { segment ->
        val hit = project(point, route.points[segment], route.points[segment + 1])
        val length = route.along[segment + 1] - route.along[segment]
        Match(route.along[segment] + length * hit.share, hit.meters)
    }.minBy { it.offset }
}

fun follow(route: Route, before: Progress, fix: Fix): Progress {
    val anchor = before.anchor ?: fix.point
    val stepped = metersBetween(anchor, fix.point) >= HEADING_STEP_METERS
    val heading = if (stepped) bearing(anchor, fix.point) else before.heading
    val limit = tolerance(route.mode, fix.accuracy)
    val near = nearest(route, fix.point, before.along - 60..before.along + 250 + fix.speed * 10)
    val match = if (near.offset <= limit) near else nearest(route, fix.point, 0.0..route.meters).takeIf { it.offset < limit / 2 } ?: near
    val wrongWay = stepped && fix.speed > 2.5 && heading != null && angleBetween(heading, route.bearingAt(match.along)) > 130
    val strayed = when {
        match.offset > limit || (wrongWay && match.along < before.along) -> before.strayed + 1
        else -> 0
    }
    val next = route.maneuvers.indexOfFirst { route.along[it.startIndex] > match.along + 1 }.takeIf { it >= 0 } ?: route.maneuvers.lastIndex
    return Progress(
        along = match.along,
        offset = match.offset,
        strayed = strayed,
        next = next,
        arrived = before.arrived || (route.meters - match.along < ARRIVAL_METERS && match.offset <= limit),
        heading = heading,
        anchor = if (stepped) fix.point else anchor,
    )
}
