package io.github.leonardroepcke.maps.data

import android.content.Context
import android.util.Log
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.ValhallaException
import io.github.leonardroepcke.maps.core.Found
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.covering
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

private const val ROUTING_CACHE_BYTES = 64_000_000

class OpenRegion(val region: Region, private val folder: File) : Closeable {
    val map by lazy { PmTiles(File(folder, "map")) }
    val search by lazy { SearchIndex(File(folder, "search")) }
    private val engine = lazy { Valhalla(writeConfig().path) }

    fun route(request: RouteRequest): Route? = try {
        decodeRoute(engine.value.routeRaw(encodeRequest(request)), request.mode, Route.Source.PHONE)
    } catch (error: ValhallaException) {
        Log.i("Maps", "No route: ${error.message}")
        null
    }

    fun warmUp() {
        engine.value
        search.find("a")
    }

    override fun close() {
        runCatching { map.close() }
        runCatching { search.close() }
        if (engine.isInitialized()) engine.value.close()
    }

    private fun writeConfig(): File {
        val text = Valhalla::class.java.getResourceAsStream("/com/valhalla/valhalla/default.json")?.use { it.readBytes().decodeToString() }
            ?: throw IOException("The routing settings are missing")
        val config = JSONObject(text)
        config.getJSONObject("mjolnir").put("tile_extract", File(folder, "routing").path).put("tile_dir", File(folder, "none").path)
            .put("max_cache_size", ROUTING_CACHE_BYTES)
        listOf("traffic_extract", "admin", "landmarks", "timezone", "transit_dir").forEach { config.getJSONObject("mjolnir").remove(it) }
        config.remove("additional_data")
        config.getJSONObject("logging").put("type", "")
        return File(folder, "routing.json").apply { writeText(config.toString()) }
    }
}

class Regions(context: Context) {
    val home = File(context.filesDir, "regions").apply { mkdirs() }
    private val opened = ConcurrentHashMap<String, OpenRegion>()
    private val state = MutableStateFlow(readInstalled())
    val installed: StateFlow<List<Region>> = state.asStateFlow()

    fun open(region: Region): OpenRegion = opened.computeIfAbsent(region.id) { OpenRegion(region, File(home, region.id)) }

    fun covering(vararg points: LatLon): OpenRegion? = state.value.covering(*points)?.let(::open)

    fun find(query: String): List<Found> = state.value.flatMap { open(it).search.find(query) }

    fun nearest(point: LatLon): Found? = covering(point)?.search?.nearest(point)

    @Synchronized
    fun install(region: Region, prepared: File) {
        val target = File(home, region.id)
        File(prepared, "region.json").writeText(encodeRegion(region).toString())
        opened.remove(region.id)?.close()
        target.deleteRecursively()
        if (!prepared.renameTo(target)) throw IOException("The place could not be saved")
        state.value = readInstalled()
    }

    @Synchronized
    fun remove(id: String) {
        state.value = state.value.filterNot { it.id == id }
        opened.remove(id)?.close()
        File(home, id).deleteRecursively()
    }

    private fun readInstalled(): List<Region> = home.listFiles().orEmpty().map { File(it, "region.json") }.filter(File::exists)
        .mapNotNull { file -> runCatching { decodeRegion(JSONObject(file.readText())) }.getOrNull() }
}
