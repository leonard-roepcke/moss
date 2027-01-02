package io.github.leonardroepcke.maps.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val METERS_PER_DEGREE = 111_194.93

data class LatLon(val lat: Double, val lon: Double)

data class Box(val west: Double, val south: Double, val east: Double, val north: Double) {
    val area: Double get() = (east - west) * (north - south)

    operator fun contains(point: LatLon): Boolean = point.lon in west..east && point.lat in south..north

    fun touches(other: Box): Boolean = west < other.east && east > other.west && south < other.north && north > other.south

    fun covers(other: Box): Boolean = other.west >= west && other.east <= east && other.south >= south && other.north <= north
}

fun validPoint(lat: Double, lon: Double): LatLon? = LatLon(lat, lon).takeIf { abs(lat) <= 90 && abs(lon) <= 180 }

fun metersBetween(from: LatLon, to: LatLon): Double {
    val east = (to.lon - from.lon) * cos(Math.toRadians((from.lat + to.lat) / 2))
    return hypot(to.lat - from.lat, east) * METERS_PER_DEGREE
}

fun bearing(from: LatLon, to: LatLon): Double {
    val start = Math.toRadians(from.lat)
    val end = Math.toRadians(to.lat)
    val turn = Math.toRadians(to.lon - from.lon)
    val angle = atan2(sin(turn) * cos(end), cos(start) * sin(end) - sin(start) * cos(end) * cos(turn))
    return (Math.toDegrees(angle) + 360) % 360
}

fun angleBetween(first: Double, second: Double): Double {
    val turn = abs(first - second) % 360
    return if (turn > 180) 360 - turn else turn
}

data class Projection(val share: Double, val point: LatLon, val meters: Double)

fun project(point: LatLon, from: LatLon, to: LatLon): Projection {
    val shrink = cos(Math.toRadians(point.lat))
    val east = (to.lon - from.lon) * shrink
    val north = to.lat - from.lat
    val length = east * east + north * north
    val raw = if (length == 0.0) 0.0 else ((point.lon - from.lon) * shrink * east + (point.lat - from.lat) * north) / length
    val share = raw.coerceIn(0.0, 1.0)
    val spot = between(from, to, share)
    return Projection(share, spot, metersBetween(point, spot))
}

fun between(from: LatLon, to: LatLon, share: Double): LatLon =
    LatLon(from.lat + (to.lat - from.lat) * share, from.lon + (to.lon - from.lon) * share)

fun boxOf(points: List<LatLon>): Box =
    Box(points.minOf { it.lon }, points.minOf { it.lat }, points.maxOf { it.lon }, points.maxOf { it.lat })

fun decodePolyline(text: String, precision: Double = 1e6): List<LatLon> {
    val points = ArrayList<LatLon>(text.length / 4)
    var index = 0
    var lat = 0
    var lon = 0
    fun next(): Int {
        var value = 0
        var shift = 0
        do {
            val part = text[index++].code - 63
            value = value or ((part and 0x1f) shl shift)
            shift += 5
        } while (part >= 0x20)
        return if (value and 1 != 0) (value shr 1).inv() else value shr 1
    }
    while (index < text.length) {
        lat += next()
        lon += next()
        points += LatLon(lat / precision, lon / precision)
    }
    return points
}
