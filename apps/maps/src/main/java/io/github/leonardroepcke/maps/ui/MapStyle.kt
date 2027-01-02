package io.github.leonardroepcke.maps.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import io.github.leonardroepcke.maps.data.TILE_HOST
import io.github.leonardroepcke.moss.ui.MossColors
import org.json.JSONArray
import org.json.JSONObject

private const val ROAD_LIMIT = 18

fun hex(color: Color): String = "#%06X".format(color.toArgb() and 0xFFFFFF)

private data class Palette(
    val land: Color,
    val green: Color,
    val wood: Color,
    val built: Color,
    val water: Color,
    val house: Color,
    val road: Color,
    val casing: Color,
    val main: Color,
    val motorway: Color,
)

private fun palette(colors: MossColors): Palette = with(colors) {
    if (dark) {
        Palette(
            land = background, green = lerp(background, accent, 0.10f), wood = lerp(background, accent, 0.16f), built = surfaceMuted,
            water = lerp(background, info, 0.24f), house = lerp(surface, line, 0.5f), road = lerp(line, lineStrong, 0.25f), casing = background,
            main = lerp(line, lineStrong, 0.6f), motorway = lerp(background, warning, 0.5f),
        )
    } else {
        Palette(
            land = background, green = lerp(background, accent, 0.16f), wood = lerp(background, accent, 0.27f),
            built = lerp(background, surfaceMuted, 0.7f),
            water = lerp(surface, info, 0.32f), house = line, road = surface, casing = lerp(line, lineStrong, 0.25f),
            main = lerp(surface, highlight.copy(alpha = 1f), 0.4f), motorway = lerp(surface, highlight.copy(alpha = 1f), 0.95f),
        )
    }
}

private fun list(vararg values: Any): JSONArray = JSONArray().also { array -> values.forEach(array::put) }

private fun zooms(base: Double, vararg stops: Pair<Number, Number>): JSONArray =
    list("interpolate", list("exponential", base), list("zoom")).also { array -> stops.forEach { (zoom, value) -> array.put(zoom).put(value) } }

private fun has(field: String, vararg values: String): JSONArray = list("match", list("get", field), list(*values), true, false)

private fun layer(
    id: String,
    type: String,
    source: String,
    paint: Map<String, Any>,
    layout: Map<String, Any> = emptyMap(),
    filter: JSONArray? = null,
    from: Number? = null,
): JSONObject = JSONObject().put("id", id).put("type", type).put("source", "map").put("source-layer", source)
    .put("paint", JSONObject(paint)).put("layout", JSONObject(layout)).apply {
        filter?.let { put("filter", it) }
        from?.let { put("minzoom", it) }
    }

private fun areas(colors: Palette): List<JSONObject> = listOf(
    layer(
        "built",
        "fill",
        "landuse",
        mapOf("fill-color" to hex(colors.built)),
        filter = has("class", "residential", "commercial", "industrial", "retail"),
    ),
    layer("green", "fill", "landcover", mapOf("fill-color" to hex(colors.green)), filter = has("class", "grass", "farmland", "wetland")),
    layer("wood", "fill", "landcover", mapOf("fill-color" to hex(colors.wood), "fill-opacity" to 0.8), filter = has("class", "wood")),
    layer("park", "fill", "landuse", mapOf("fill-color" to hex(colors.green)), filter = has("class", "cemetery", "pitch", "playground", "stadium")),
    layer("water", "fill", "water", mapOf("fill-color" to hex(colors.water))),
    layer("stream", "line", "waterway", mapOf("line-color" to hex(colors.water), "line-width" to zooms(1.4, 8 to 0.5, 18 to 8))),
    layer("house", "fill", "building", mapOf("fill-color" to hex(colors.house), "fill-opacity" to zooms(1.0, 13 to 0, 15 to 1)), from = 13),
)

private data class Road(val id: String, val classes: List<String>, val color: Color, val from: Int, val start: Double, val wide: Int)

private fun roads(colors: Palette): List<JSONObject> {
    val kinds = listOf(
        Road("lane", listOf("service", "track", "raceway"), colors.road, 13, 0.3, 9),
        Road("minor", listOf("minor"), colors.road, 12, 0.4, 16),
        Road("tertiary", listOf("tertiary"), colors.road, 10, 0.5, 20),
        Road("secondary", listOf("primary", "secondary"), colors.main, 7, 0.6, 24),
        Road("trunk", listOf("trunk", "motorway"), colors.motorway, 5, 0.7, 28),
    )
    val round = mapOf("line-cap" to "round", "line-join" to "round")
    fun line(road: Road, color: Color, extra: Double, id: String) = layer(
        id, "line", "transportation",
        mapOf("line-color" to hex(color), "line-width" to zooms(1.5, road.from to road.start + extra, ROAD_LIMIT to road.wide + extra * 3)),
        round, has("class", *road.classes.toTypedArray()), road.from,
    )
    val casings = kinds.map { line(it, colors.casing, 0.9, "${it.id}-edge") }
    return casings + kinds.map { line(it, it.color, 0.0, it.id) }
}

private fun paths(colors: MossColors, palette: Palette): List<JSONObject> {
    val path = has("class", "path")
    val cycle = has("subclass", "cycleway")
    val width = zooms(1.4, 13 to 0.8, 18 to 3)
    val ferry = lerp(palette.water, colors.info, 0.45f)
    return listOf(
        layer("path", "line", "transportation", mapOf("line-color" to hex(lerp(palette.land, colors.lineStrong, 0.7f)), "line-width" to width,
            "line-dasharray" to list(2, 1.5)), filter = list("all", path, list("!", cycle)), from = 14),
        layer("cycle", "line", "transportation", mapOf("line-color" to hex(lerp(palette.land, colors.accent, 0.75f)), "line-width" to width),
            filter = list("all", path, cycle), from = 12),
        layer("rail", "line", "transportation", mapOf("line-color" to hex(lerp(palette.land, colors.lineStrong, 0.6f)), "line-width" to
            zooms(1.4, 10 to 0.6, 18 to 3)), filter = has("class", "rail", "transit"), from = 10),
        layer("ferry", "line", "transportation", mapOf("line-color" to hex(ferry), "line-dasharray" to list(3, 3), "line-width" to 1),
            filter = has("class", "ferry"), from = 9),
        layer("border", "line", "boundary", mapOf("line-color" to hex(colors.muted), "line-dasharray" to list(4, 2), "line-width" to
            zooms(1.2, 3 to 0.6, 12 to 1.6)), filter = list("<=", list("get", "admin_level"), 2)),
    )
}

private val name = list("coalesce", list("get", "name:latin"), list("get", "name"))

private fun label(id: String, source: String, colors: MossColors, size: Any, more: Label = Label()): JSONObject = layer(
    id, "symbol", source,
    mapOf("text-color" to hex(more.color ?: colors.ink), "text-halo-color" to hex(colors.background), "text-halo-width" to 1.4) + more.paint,
    mapOf(
        "text-field" to more.text,
        "text-font" to list(if (more.bold) "Bold" else "Regular"),
        "text-size" to size,
        "text-max-width" to 8,
    ) + more.layout,
    more.filter, more.from,
)

private data class Label(
    val filter: JSONArray? = null,
    val from: Number? = null,
    val color: Color? = null,
    val bold: Boolean = false,
    val text: Any = name,
    val layout: Map<String, Any> = emptyMap(),
    val paint: Map<String, Any> = emptyMap(),
)

private fun labels(colors: MossColors): List<JSONObject> {
    val along = mapOf("symbol-placement" to "line")
    val dotted = mapOf("text-anchor" to "top", "text-offset" to list(0, 0.5), "symbol-sort-key" to list("get", "rank"))
    val places = mapOf("symbol-sort-key" to list("coalesce", list("get", "rank"), 20))
    val nice = has("class", "restaurant", "cafe", "bar", "beer", "fast_food", "ice_cream",
        "shop", "grocery", "lodging", "museum", "attraction", "castle",
        "college", "school", "hospital", "pharmacy", "library", "town_hall", "theatre", "cinema", "park", "fuel", "bakery", "campsite", "harbor",
        "place_of_worship", "bank", "post", "swimming")
    val rail = has("class", "railway", "airport", "ferry_terminal")
    val spots = list("any", list("all", nice, list("<=", list("get", "rank"), zoomRank())), rail)
    return listOf(
        label("number", "housenumber", colors, 10, Label(from = 17, color = colors.muted, text = list("get", "housenumber"))),
        layer("spot-dot", "circle", "poi", mapOf("circle-radius" to 3, "circle-color" to hex(colors.info), "circle-stroke-width" to 1,
            "circle-stroke-color" to hex(colors.background)), filter = spots, from = 14),
        label("spot", "poi", colors, 11, Label(spots, 14, colors.info, layout = dotted)),
        label("street", "transportation_name", colors, zooms(1.0, 12 to 10, 18 to 14), Label(from = 12, color = colors.muted, layout = along)),
        label("river", "waterway", colors, 11, Label(from = 12, color = colors.info, layout = along)),
        label("lake", "water_name", colors, zooms(1.0, 6 to 11, 14 to 15), Label(color = colors.info)),
        label("quarter", "place", colors, zooms(1.0, 11 to 10, 15 to 13), Label(has("class", "suburb", "quarter", "neighbourhood", "hamlet"), 12,
            colors.muted, layout = places)),
        label("village", "place", colors, zooms(1.0, 9 to 11, 15 to 16), Label(has("class", "village"), 10, layout = places)),
        label("town", "place", colors, zooms(1.0, 6 to 11, 14 to 19), Label(has("class", "town"), 7, layout = places)),
        label("city", "place", colors, zooms(1.0, 4 to 11, 13 to 22), Label(has("class", "city"), 4, bold = true, layout = places)),
        label("country", "place", colors, zooms(1.0, 2 to 11, 7 to 18), Label(has("class", "country"), color = colors.muted, bold = true)),
    )
}

private fun zoomRank(): JSONArray = list("step", list("zoom"), 6, 15, 14, 16, 40, 17, 500)

fun mapStyle(colors: MossColors): String {
    val palette = palette(colors)
    val base = JSONObject().put("id", "land").put("type", "background").put("paint", JSONObject().put("background-color", hex(palette.land)))
    val source = JSONObject().put("type", "vector").put("tiles", list("https://$TILE_HOST/tiles/{z}/{x}/{y}")).put("minzoom", 0).put("maxzoom", 14)
    val layers = listOf(base) + areas(palette) + paths(colors, palette) + roads(palette) + labels(colors)
    return JSONObject().put("version", 8).put("glyphs", "https://$TILE_HOST/fonts/{fontstack}/{range}.pbf")
        .put("sources", JSONObject().put("map", source)).put("layers", JSONArray(layers)).toString()
}
