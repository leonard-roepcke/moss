package io.github.leonardroepcke.maps

import io.github.leonardroepcke.maps.core.Box
import io.github.leonardroepcke.maps.core.Found
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Link
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.RegionFile
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.Tile
import io.github.leonardroepcke.maps.core.corridor
import io.github.leonardroepcke.maps.core.covering
import io.github.leonardroepcke.maps.core.decodePolyline
import io.github.leonardroepcke.maps.core.distanceText
import io.github.leonardroepcke.maps.core.durationText
import io.github.leonardroepcke.maps.core.fold
import io.github.leonardroepcke.maps.core.geoLink
import io.github.leonardroepcke.maps.core.hilbertId
import io.github.leonardroepcke.maps.core.matchExpression
import io.github.leonardroepcke.maps.core.merge
import io.github.leonardroepcke.maps.core.metersBetween
import io.github.leonardroepcke.maps.core.parseLink
import io.github.leonardroepcke.maps.core.parseShared
import io.github.leonardroepcke.maps.core.put
import io.github.leonardroepcke.maps.core.rankFound
import io.github.leonardroepcke.maps.core.readGpx
import io.github.leonardroepcke.maps.core.regionRows
import io.github.leonardroepcke.maps.core.tileAt
import io.github.leonardroepcke.maps.core.tileBox
import io.github.leonardroepcke.maps.core.writeGpx
import io.github.leonardroepcke.maps.data.decodePins
import io.github.leonardroepcke.maps.data.decodeRegion
import io.github.leonardroepcke.maps.data.encodePins
import io.github.leonardroepcke.maps.data.encodeRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val minster = LatLon(47.6634, 9.1759)

private fun region(
    id: String,
    box: Box,
    version: String = "2026-01-01",
) = RegionFile("$id.gz", 10, 20, "aa").let { Region(id, id, "", box, version, it, it, it) }

class CoreTest {
    @Test
    fun `reads geo links`() {
        assertEquals(Link.Show(Spot("", "", minster)), parseLink("geo:47.6634,9.1759"))
        assertEquals(Link.Show(Spot("", "", minster)), parseLink("geo:47.6634,9.1759;u=35?z=12"))
        assertEquals(Link.Show(Spot("Münster Konstanz", "", minster)), parseLink("geo:0,0?q=47.6634,9.1759(M%C3%BCnster+Konstanz)"))
        assertEquals(Link.Find("Marktstätte 1, Konstanz"), parseLink("geo:0,0?q=Marktst%C3%A4tte%201%2C%20Konstanz"))
        assertNull(parseLink("geo:200,9"))
        assertNull(parseLink("https://example.org"))
    }

    @Test
    fun `reads moss links`() {
        assertEquals(Link.Show(Spot("Home", "", minster)), parseLink("moss://maps/show?lat=47.6634&lon=9.1759&label=Home"))
        assertEquals(Link.Find("Uni Konstanz"), parseLink("moss://maps/show?query=Uni%20Konstanz"))
        assertNull(parseLink("moss://maps/show?lat=x&lon=9"))
        assertNull(parseLink("moss://maps/delete?query=a"))
    }

    @Test
    fun `reads shared text and writes a link it can read`() {
        val spot = Spot("Café (am See)", "", minster)
        assertEquals(Link.Show(Spot("", "", minster)), parseShared(" 47.6634, 9.1759 "))
        assertEquals(Link.Find("Marktstätte 1"), parseShared("\nMarktstätte 1\nKonstanz"))
        assertEquals(Link.Show(spot), parseLink(geoLink(spot)))
        assertEquals(Link.Show(spot), parseShared("Café\n" + geoLink(spot)))
    }

    @Test
    fun `gpx keeps names, groups and special characters`() {
        val pins = listOf(Pin(1, "Tom & \"Jerry\" <3", "Friends", minster), Pin(2, "Übung", "", LatLon(-1.5, -2.25)))
        val read = readGpx(writeGpx(pins).byteInputStream())
        assertEquals(pins.map { it.copy(id = 0) }, read)
        assertEquals(pins, pins.merge(read))
    }

    @Test
    fun `gpx ignores entities and broken points`() {
        val text = """<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY bad SYSTEM "file:///etc/hostname">]>
            <gpx><wpt lat="95" lon="1"><name>no</name></wpt><wpt lat="1" lon="2"><name>a&bad;b</name></wpt></gpx>"""
        assertEquals(listOf(Pin(0, "ab", "", LatLon(1.0, 2.0))), readGpx(text.byteInputStream()))
    }

    @Test
    fun `pins get new ids and are replaced`() {
        val pins = emptyList<Pin>().put(Pin(0, "one", "", minster)).put(Pin(0, "two", "", minster))
        assertEquals(listOf(1L, 2L), pins.map { it.id })
        assertEquals("new", pins.put(pins[0].copy(name = "new"))[0].name)
        assertEquals(pins, decodePins(encodePins(pins)))
    }

    @Test
    fun `search text matches the region builder`() {
        val same = mapOf(
            "Marktstätte" to "marktstaette",
            "Reichenaustr. 37" to "reichenaustrasse 37",
            "Café de l'Île" to "cafe de l ile",
            "Straße" to "strasse",
        )
        same.forEach { (text, folded) -> assertEquals(folded, fold(text)) }
        assertEquals("uni* kon*", matchExpression("Uni Kon"))
        assertEquals("uni kon", matchExpression("Uni Kon", whole = true))
        assertNull(matchExpression(" -*\" "))
    }

    @Test
    fun `search prefers exact and near places`() {
        fun found(name: String, lat: Double, rank: Int = 5) = Found(Spot(name, "$lat", LatLon(lat, 9.17)), "Shop", rank)
        val list = listOf(found("Konstanzer Hof", 47.66), found("Konstanz", 47.67, 0), found("Rewe", 47.9), found("Rewe", 47.66))
        assertEquals("Konstanz", rankFound(list, "konstanz", minster).first().spot.name)
        assertEquals(47.66, rankFound(list, "rewe", minster).first().spot.point.lat, 0.0)
    }

    @Test
    fun `tile numbers follow the pmtiles order`() {
        val expected = mapOf(
            Tile(0, 0, 0) to 0L,
            Tile(1, 0, 0) to 1L,
            Tile(1, 0, 1) to 2L,
            Tile(1, 1, 1) to 3L,
            Tile(1, 1, 0) to 4L,
            Tile(2, 0, 0) to 5L,
        )
        expected.forEach { (tile, id) -> assertEquals(id, hilbertId(tile)) }
        val all = (0..31).flatMap { column -> (0..31).map { hilbertId(Tile(5, column, it)) } }
        assertEquals((341L until 341 + 1024).toList(), all.sorted())
    }

    @Test
    fun `tiles contain their points`() {
        val tile = tileAt(minster, 14)
        assertEquals(Tile(14, 8609, 5718), tile)
        assertTrue(minster in tileBox(tile))
    }

    @Test
    fun `corridor covers the way and respects the limit`() {
        val way = listOf(minster, LatLon(48.137, 11.575))
        val tiles = corridor(way)
        assertTrue(tiles.size <= 3000 && tileAt(LatLon(47.90, 10.375), 14) in tiles)
        assertTrue(tileAt(way.last(), 14) in tiles)
        val long = corridor(listOf(minster, LatLon(41.9, 12.5), LatLon(38.7, -9.1)))
        assertTrue(long.size <= 3000 && long.maxOf { it.zoom } < 14)
    }

    @Test
    fun `corridor takes heavy overview tiles only where the way crosses them`() {
        val tiles = corridor(listOf(minster, LatLon(47.7819, 9.6127)))
        assertEquals((0..6).map { tileAt(minster, it) }, tiles.filter { it.zoom <= 6 })
        assertTrue(tiles.count { it.zoom == 14 } > 27)
    }

    @Test
    fun `smallest covering region wins`() {
        val big = region("big", Box(0.0, 40.0, 20.0, 50.0))
        val small = region("small", Box(9.0, 47.0, 10.0, 48.0))
        assertEquals(small, listOf(big, small).covering(minster))
        assertEquals(big, listOf(big, small).covering(minster, LatLon(45.0, 5.0)))
        assertNull(listOf(small).covering(LatLon(45.0, 5.0)))
    }

    @Test
    fun `region list shows updates and keeps removed offers`() {
        val box = Box(0.0, 0.0, 1.0, 1.0)
        val rows = regionRows(listOf(region("old", box), region("gone", box)), listOf(region("old", box, "2026-02-01"), region("new", box)))
        assertEquals(listOf("gone" to false, "old" to true, "new" to false), rows.map { it.region.id to it.updatable })
    }

    @Test
    fun `regions survive storage and unsafe names are refused`() {
        val saved = region("konstanz", Box(8.7, 47.5, 9.6, 47.9))
        assertEquals(saved, decodeRegion(encodeRegion(saved)))
        assertThrows(IllegalArgumentException::class.java) { decodeRegion(encodeRegion(saved.copy(id = "../x"))) }
        val file = saved.map.copy(file = "../../x")
        assertThrows(IllegalArgumentException::class.java) { decodeRegion(encodeRegion(saved.copy(map = file))) }
    }

    @Test
    fun `polyline and texts`() {
        val points = decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 1e5)
        assertEquals(listOf(LatLon(38.5, -120.2), LatLon(40.7, -120.95), LatLon(43.252, -126.453)), points)
        assertEquals(1112.0, metersBetween(LatLon(47.0, 9.0), LatLon(47.01, 9.0)), 1.0)
        assertEquals(listOf("40 m", "350 m", "1.0 km", "12.3 km", "120 km"), listOf(42.0, 340.0, 990.0, 12_340.0, 120_400.0).map(::distanceText))
        assertEquals(listOf("1 min", "59 min", "1 h 0 min"), listOf(5.0, 3540.0, 3600.0).map(::durationText))
    }
}
