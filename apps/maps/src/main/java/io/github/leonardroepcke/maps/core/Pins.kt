package io.github.leonardroepcke.maps.core

data class Pin(val id: Long, val name: String, val group: String, val point: LatLon) {
    fun spot(): Spot = Spot(name, group, point, id)
}

fun List<Pin>.put(pin: Pin): List<Pin> = when {
    pin.id == 0L -> this + pin.copy(id = (maxOfOrNull { it.id } ?: 0) + 1)
    else -> map { if (it.id == pin.id) pin else it }
}

fun List<Pin>.without(id: Long): List<Pin> = filterNot { it.id == id }

fun List<Pin>.groups(): Map<String, List<Pin>> = sortedBy { it.name.lowercase() }.groupBy { it.group }.toSortedMap()

fun List<Pin>.merge(imported: List<Pin>): List<Pin> = imported.fold(this) { pins, pin ->
    val known = pins.any { it.name == pin.name && metersBetween(it.point, pin.point) < 1 }
    if (known) pins else pins.put(pin.copy(id = 0))
}
