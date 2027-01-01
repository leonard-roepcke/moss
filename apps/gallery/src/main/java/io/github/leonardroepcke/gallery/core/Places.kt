package io.github.leonardroepcke.gallery.core

data class PlaceOnMap(val latitude: Double, val longitude: Double)

private val isoPlace = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?).*""")

fun placeFromText(text: String): PlaceOnMap? {
    val (latitude, longitude) = isoPlace.matchEntire(text)?.destructured ?: return null
    return PlaceOnMap(latitude.toDouble(), longitude.toDouble())
}

fun mapLink(place: PlaceOnMap, encodedLabel: String): String =
    "moss://maps/show?lat=${place.latitude}&lon=${place.longitude}&label=$encodedLabel"
