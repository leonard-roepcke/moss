package io.github.leonardroepcke.maps.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Mode
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.Tile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Trip(val id: Long, val from: Spot, val to: Spot, val route: Route, val complete: Boolean)

class Trips(context: Context) : SQLiteOpenHelper(context, "trips.db", null, 1) {
    private val state = MutableStateFlow<List<Trip>>(emptyList())
    val all: StateFlow<List<Trip>> = state.asStateFlow()

    override fun onConfigure(database: SQLiteDatabase) = database.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(database: SQLiteDatabase) {
        database.execSQL("CREATE TABLE trips(id INTEGER PRIMARY KEY, body TEXT NOT NULL, complete INTEGER NOT NULL)")
        database.execSQL(
            "CREATE TABLE tiles(zoom INTEGER, col INTEGER, line INTEGER, data BLOB NOT NULL, PRIMARY KEY(zoom, col, line)) WITHOUT ROWID",
        )
        database.execSQL(
            "CREATE TABLE uses(trip INTEGER REFERENCES trips(id) ON DELETE CASCADE, zoom INTEGER, col INTEGER, line INTEGER, " +
                "PRIMARY KEY(trip, zoom, col, line)) WITHOUT ROWID",
        )
    }

    override fun onUpgrade(database: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun load() {
        state.value = readableDatabase.rawQuery("SELECT id, body, complete FROM trips ORDER BY id DESC", null).use { rows ->
            buildList { while (rows.moveToNext()) decode(rows.getLong(0), rows.getString(1), rows.getInt(2) == 1)?.let(::add) }
        }
    }

    fun add(from: Spot, to: Spot, route: Route): Long {
        val values = ContentValues().apply {
            put("body", encode(from, to, route))
            put("complete", 0)
        }
        return writableDatabase.insertOrThrow("trips", null, values).also { load() }
    }

    fun finish(id: Long) {
        writableDatabase.execSQL("UPDATE trips SET complete = 1 WHERE id = ?", arrayOf(id))
        load()
    }

    fun remove(id: Long) {
        writableDatabase.execSQL("DELETE FROM trips WHERE id = ?", arrayOf(id))
        writableDatabase.execSQL(
            "DELETE FROM tiles WHERE NOT EXISTS (" +
                "SELECT 1 FROM uses WHERE uses.zoom = tiles.zoom AND uses.col = tiles.col AND uses.line = tiles.line)",
        )
        load()
    }

    fun tile(tile: Tile): ByteArray? =
        readableDatabase.rawQuery("SELECT data FROM tiles WHERE zoom = ? AND col = ? AND line = ?", tile.keys()).use { rows ->
            if (rows.moveToFirst()) rows.getBlob(0) else null
        }

    fun keep(trip: Long, tile: Tile, data: ByteArray?) {
        val place = arrayOf<Any>(tile.zoom, tile.column, tile.row)
        if (data != null) writableDatabase.execSQL("INSERT OR REPLACE INTO tiles VALUES(?, ?, ?, ?)", arrayOf(*place, data))
        writableDatabase.execSQL("INSERT OR IGNORE INTO uses SELECT id, ?, ?, ? FROM trips WHERE id = ?", arrayOf(*place, trip))
    }

    private fun Tile.keys() = arrayOf("$zoom", "$column", "$row")

    private fun encode(from: Spot, to: Spot, route: Route): String {
        val shape = JSONArray().also { list -> route.points.forEach { list.put(it.lat).put(it.lon) } }
        return JSONObject().put("from", encodeSpot(from)).put("to", encodeSpot(to)).put("mode", route.mode.name)
            .put("source", route.source.name).put("shape", shape).put("maneuvers", encodeManeuvers(route.maneuvers)).toString()
    }

    private fun decode(id: Long, text: String, complete: Boolean): Trip? = runCatching {
        val json = JSONObject(text)
        val shape = json.getJSONArray("shape")
        val points = List(shape.length() / 2) { LatLon(shape.getDouble(it * 2), shape.getDouble(it * 2 + 1)) }
        val route = Route(
            points,
            decodeManeuvers(json.getJSONArray("maneuvers")),
            Mode.valueOf(json.getString("mode")),
            Route.Source.valueOf(json.getString("source")),
        )
        Trip(id, decodeSpot(json.getJSONObject("from")), decodeSpot(json.getJSONObject("to")), route, complete)
    }.getOrNull()
}
