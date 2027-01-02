package io.github.leonardroepcke.maps.core

data class RegionFile(val file: String, val size: Long, val unpacked: Long, val sha256: String)

data class Region(
    val id: String,
    val name: String,
    val detail: String,
    val box: Box,
    val version: String,
    val map: RegionFile,
    val search: RegionFile,
    val routing: RegionFile,
) {
    val files: List<RegionFile> get() = listOf(map, search, routing)
    val size: Long get() = files.sumOf { it.size }
}

data class RegionRow(val region: Region, val installed: Boolean, val updatable: Boolean)

fun regionRows(installed: List<Region>, offered: List<Region>): List<RegionRow> {
    val versions = installed.associateBy { it.id }
    val newer = offered.map { region ->
        val present = versions[region.id]
        RegionRow(region, present != null, present != null && region.version > present.version)
    }
    val gone = installed.filter { region -> offered.none { it.id == region.id } }.map { RegionRow(it, installed = true, updatable = false) }
    return (gone + newer).sortedWith(compareBy({ !it.installed }, { it.region.name }))
}

fun List<Region>.covering(vararg points: LatLon): Region? = filter { region -> points.all { it in region.box } }.minByOrNull { it.box.area }

fun safeName(name: String): Boolean = Regex("[A-Za-z0-9][A-Za-z0-9._-]*").matches(name)
