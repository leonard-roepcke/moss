package io.github.leonardroepcke.maps.data

import io.github.leonardroepcke.maps.core.Box
import io.github.leonardroepcke.maps.core.Found
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Maneuver
import io.github.leonardroepcke.maps.core.Mode
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.RegionFile
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.Turn
import io.github.leonardroepcke.maps.core.TurnKind
import io.github.leonardroepcke.maps.core.decodePolyline
import io.github.leonardroepcke.maps.core.safeName
import io.github.leonardroepcke.maps.core.turnOf
import org.json.JSONArray
import org.json.JSONObject

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

fun encodePins(pins: List<Pin>): String = JSONArray(
    pins.map { JSONObject().put("id", it.id).put("name", it.name).put("group", it.group).put("lat", it.point.lat).put("lon", it.point.lon) },
).toString()

fun decodePins(text: String): List<Pin> = JSONArray(text).objects().map {
    Pin(it.getLong("id"), it.getString("name"), it.optString("group"), LatLon(it.getDouble("lat"), it.getDouble("lon")))
}

fun encodeSpot(spot: Spot): JSONObject =
    JSONObject().put("name", spot.name).put("detail", spot.detail).put("lat", spot.point.lat).put("lon", spot.point.lon)

fun decodeSpot(json: JSONObject): Spot = Spot(json.getString("name"), json.optString("detail"), LatLon(json.getDouble("lat"), json.getDouble("lon")))

fun decodeRegions(text: String): List<Region> = JSONArray(text).objects().map(::decodeRegion)

fun decodeRegion(json: JSONObject): Region {
    val box = json.getJSONArray("box")
    val files = json.getJSONObject("files")
    val id = json.getString("id")
    require(safeName(id)) { "Unsafe region name" }
    return Region(
        id,
        json.getString("name"),
        json.optString("detail"),
        Box(box.getDouble(0), box.getDouble(1), box.getDouble(2), box.getDouble(3)),
        json.getString("version"),
        decodeFile(files.getJSONObject("map")),
        decodeFile(files.getJSONObject("search")),
        decodeFile(files.getJSONObject("routing")),
    )
}

private fun decodeFile(json: JSONObject): RegionFile {
    val name = json.getString("file")
    require(safeName(name)) { "Unsafe file name" }
    return RegionFile(name, json.getLong("size"), json.getLong("unpacked"), json.getString("sha256"))
}

fun encodeRegion(region: Region): JSONObject {
    fun file(it: RegionFile) = JSONObject().put("file", it.file).put("size", it.size).put("unpacked", it.unpacked).put("sha256", it.sha256)
    val box = region.box
    return JSONObject().put("id", region.id).put("name", region.name).put("detail", region.detail).put("version", region.version)
        .put("box", JSONArray(listOf(box.west, box.south, box.east, box.north)))
        .put("files", JSONObject().put("map", file(region.map)).put("search", file(region.search)).put("routing", file(region.routing)))
}

data class RouteRequest(val from: LatLon, val to: LatLon, val mode: Mode, val heading: Int? = null, val german: Boolean = false)

fun encodeRequest(request: RouteRequest): String {
    fun place(point: LatLon) = JSONObject().put("lat", point.lat).put("lon", point.lon)
    val start = place(request.from)
    request.heading?.let { start.put("heading", it).put("heading_tolerance", 60) }
    return JSONObject()
        .put("locations", JSONArray(listOf(start, place(request.to))))
        .put("costing", request.mode.costing)
        .put("units", "kilometers")
        .put("language", if (request.german) "de-DE" else "en-US")
        .toString()
}

fun decodeRoute(text: String, mode: Mode, source: Route.Source): Route? {
    val trip = JSONObject(text).optJSONObject("trip") ?: return null
    val leg = trip.getJSONArray("legs").getJSONObject(0)
    val points = decodePolyline(leg.getString("shape")).let { if (it.size == 1) it + it else it }
    val maneuvers = leg.getJSONArray("maneuvers").objects().map { step ->
        val instruction = step.getString("instruction")
        val names = step.optJSONArray("street_names")
        val now = step.optString("verbal_pre_transition_instruction", instruction)
        Maneuver(
            turnOf(step.getInt("type"), step.optInt("roundabout_exit_count")),
            instruction,
            if (names == null) "" else (0 until names.length()).joinToString(" / ") { names.getString(it) },
            step.optString("verbal_transition_alert_instruction", instruction),
            now,
            step.getDouble("time"),
            step.getInt("begin_shape_index").coerceIn(0, points.lastIndex),
        )
    }
    return if (points.size < 2 || maneuvers.isEmpty()) null else Route(points, maneuvers, mode, source)
}

fun decodePhoton(text: String): List<Found> = JSONObject(text).getJSONArray("features").objects().mapNotNull { feature ->
    val values = feature.getJSONObject("properties")
    val place = feature.getJSONObject("geometry").getJSONArray("coordinates")
    val street = listOf(values.optString("street"), values.optString("housenumber")).filter(String::isNotBlank).joinToString(" ")
    val name = values.optString("name").ifBlank { street }
    val town = listOf(values.optString("postcode"), values.optString("city")).filter(String::isNotBlank).joinToString(" ")
    val detail = listOf(street.takeIf { it != name }.orEmpty(), town, values.optString("country")).filter(String::isNotBlank).joinToString(", ")
    if (name.isBlank()) return@mapNotNull null
    Found(Spot(name, detail, LatLon(place.getDouble(1), place.getDouble(0))), values.optString("osm_value").replace('_', ' '), 0)
}

fun encodeManeuvers(maneuvers: List<Maneuver>): JSONArray = JSONArray(
    maneuvers.map {
        JSONObject().put("kind", it.turn.kind.name).put("angle", it.turn.angle).put("exit", it.turn.exit)
            .put("instruction", it.instruction).put("street", it.street).put("alert", it.alert).put("now", it.now)
            .put("seconds", it.seconds).put("start", it.startIndex)
    },
)

fun decodeManeuvers(list: JSONArray): List<Maneuver> = list.objects().map {
    Maneuver(
        Turn(TurnKind.valueOf(it.getString("kind")), it.getInt("angle"), it.getInt("exit")),
        it.getString("instruction"),
        it.getString("street"),
        it.getString("alert"),
        it.getString("now"),
        it.getDouble("seconds"),
        it.getInt("start"),
    )
}
