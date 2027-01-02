package io.github.leonardroepcke.maps.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.leonardroepcke.maps.core.Found
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.matchExpression
import io.github.leonardroepcke.maps.core.metersBetween
import java.io.Closeable
import java.io.File

private const val COLUMNS = "name, detail, kind, lat, lon, rank"
private const val NEARBY_METERS = 60.0

class SearchIndex(file: File) : Closeable {
    private val database = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)

    fun find(query: String): List<Found> {
        val matches = listOfNotNull(matchExpression(query, whole = true), matchExpression(query))
        return matches.flatMap(::lookup).distinct()
    }

    fun nearest(point: LatLon): Found? {
        val lat = (point.lat * 1e6).toInt()
        val lon = (point.lon * 1e6).toInt()
        val query = "SELECT $COLUMNS FROM places WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? AND rank >= 5"
        val limits = arrayOf(lat - 700, lat + 700, lon - 1000, lon + 1000).map(Int::toString).toTypedArray()
        return database.rawQuery(query, limits).use(::read)
            .map { it to metersBetween(point, it.spot.point) }
            .filter { it.second < NEARBY_METERS }
            .minByOrNull { (found, meters) -> meters + if (found.kind == "Address") 0 else 25 }?.first
    }

    override fun close() = database.close()

    private fun lookup(match: String): List<Found> = database.rawQuery(
        "SELECT $COLUMNS FROM places WHERE id IN (SELECT docid FROM words WHERE words MATCH ? ORDER BY docid LIMIT 400)",
        arrayOf(match),
    ).use(::read)

    private fun read(cursor: Cursor): List<Found> = buildList {
        while (cursor.moveToNext()) {
            val point = LatLon(cursor.getInt(3) / 1e6, cursor.getInt(4) / 1e6)
            add(Found(Spot(cursor.getString(0), cursor.getString(1), point), cursor.getString(2), cursor.getInt(5)))
        }
    }
}
