package io.github.leonardroepcke.maps.data

import android.content.Context
import android.util.AtomicFile
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Mode
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.Spot
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private const val KEPT_RECENTS = 8

data class Settings(val voice: Boolean = false, val internet: Boolean = true, val mode: Mode = Mode.BIKE)

data class View(val center: LatLon, val zoom: Double)

class Store(context: Context, private val scope: CoroutineScope) {
    private val pinFile = AtomicFile(File(context.filesDir, "pins.json"))
    private val catalogueFile = File(context.cacheDir, "regions.json")
    private val preferences = context.getSharedPreferences("maps", Context.MODE_PRIVATE)
    private val writing = Mutex()
    private val pinState = MutableStateFlow(readPins())
    private val settingState = MutableStateFlow(readSettings())
    private val recentState = MutableStateFlow(readRecents())
    val pins: StateFlow<List<Pin>> = pinState.asStateFlow()
    val settings: StateFlow<Settings> = settingState.asStateFlow()
    val recents: StateFlow<List<Spot>> = recentState.asStateFlow()

    fun changePins(change: (List<Pin>) -> List<Pin>) {
        pinState.update(change)
        scope.launch(Dispatchers.IO) { writing.withLock { writePins(pinState.value) } }
    }

    fun changeSettings(change: (Settings) -> Settings) {
        settingState.update(change)
        val now = settingState.value
        preferences.edit().putBoolean("voice", now.voice).putBoolean("internet", now.internet).putString("mode", now.mode.name).apply()
    }

    fun remember(spot: Spot) {
        recentState.update { old -> (listOf(spot) + old.filterNot { it.name == spot.name && it.detail == spot.detail }).take(KEPT_RECENTS) }
        preferences.edit().putString("recents", JSONArray(recentState.value.map(::encodeSpot)).toString()).apply()
    }

    fun forgetRecents() {
        recentState.value = emptyList()
        preferences.edit().remove("recents").apply()
    }

    fun view(): View {
        val parts = preferences.getString("view", null)?.split(' ')?.mapNotNull(String::toDoubleOrNull)
        return if (parts?.size == 3) View(LatLon(parts[0], parts[1]), parts[2]) else View(LatLon(47.6634, 9.1755), 12.5)
    }

    fun keepView(view: View) = preferences.edit().putString("view", "${view.center.lat} ${view.center.lon} ${view.zoom}").apply()

    fun catalogue(): List<Region> = runCatching { decodeRegions(catalogueFile.readText()) }.getOrDefault(emptyList())

    fun keepCatalogue(regions: List<Region>) = catalogueFile.writeText(JSONArray(regions.map(::encodeRegion)).toString())

    private fun readPins(): List<Pin> = runCatching { decodePins(pinFile.readFully().decodeToString()) }.getOrDefault(emptyList())

    private fun writePins(pins: List<Pin>) {
        val stream = pinFile.startWrite()
        stream.write(encodePins(pins).encodeToByteArray())
        pinFile.finishWrite(stream)
    }

    private fun readSettings() = Settings(
        preferences.getBoolean("voice", false),
        preferences.getBoolean("internet", true),
        runCatching { Mode.valueOf(preferences.getString("mode", "").orEmpty()) }.getOrDefault(Mode.BIKE),
    )

    private fun readRecents(): List<Spot> =
        runCatching { JSONArray(preferences.getString("recents", "[]")).objects().map { decodeSpot(JSONObject(it.toString())) } }
            .getOrDefault(emptyList())
}
