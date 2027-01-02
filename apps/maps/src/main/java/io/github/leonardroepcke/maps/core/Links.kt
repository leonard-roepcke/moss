package io.github.leonardroepcke.maps.core

import java.net.URLDecoder

sealed interface Link {
    data class Show(val spot: Spot) : Link

    data class Find(val query: String) : Link
}

private val pair = Regex("""(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)""")
private val labelled = Regex("""^(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*(?:\((.*)\))?$""")

private fun decode(text: String): String = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)

private fun parameters(query: String): Map<String, String> = query.split('&').filter { '=' in it }
    .associate { it.substringBefore('=') to decode(it.substringAfter('=')).trim() }

fun parseLink(uri: String): Link? = when {
    uri.startsWith("geo:", ignoreCase = true) -> parseGeo(uri.substring(4))
    uri.startsWith("moss://maps/show", ignoreCase = true) -> parseMoss(parameters(uri.substringAfter('?', "")))
    else -> null
}

private fun parseMoss(values: Map<String, String>): Link? {
    val lat = values["lat"]?.toDoubleOrNull()
    val lon = values["lon"]?.toDoubleOrNull()
    val point = if (lat != null && lon != null) validPoint(lat, lon) else null
    if (point != null) return Link.Show(Spot(values["label"].orEmpty(), "", point))
    return values["query"]?.takeIf(String::isNotBlank)?.let(Link::Find)
}

private fun parseGeo(body: String): Link? {
    val query = parameters(body.substringAfter('?', ""))["q"].orEmpty()
    labelled.find(query)?.let { found -> showAt(found, found.groupValues[3])?.let { return it } }
    if (query.isNotBlank()) return Link.Find(query)
    return pair.find(body.substringBefore('?').substringBefore(';'))?.let { showAt(it, "") }
}

private fun showAt(found: MatchResult, label: String): Link? =
    validPoint(found.groupValues[1].toDouble(), found.groupValues[2].toDouble())?.let { Link.Show(Spot(label, "", it)) }

fun parseShared(text: String): Link? {
    val clean = text.trim()
    val exact = labelled.find(clean)?.let { showAt(it, "") }
    val uri = Regex("""geo:\S+""").find(clean)?.value?.let(::parseLink)
    return exact ?: uri ?: clean.lineSequence().firstOrNull { it.isNotBlank() }?.take(120)?.let(Link::Find)
}

fun geoLink(spot: Spot): String {
    val place = "${spot.point.lat},${spot.point.lon}"
    val label = java.net.URLEncoder.encode(spot.name, "UTF-8").replace("+", "%20")
    return "geo:$place?q=$place" + if (spot.name.isBlank()) "" else "($label)"
}
