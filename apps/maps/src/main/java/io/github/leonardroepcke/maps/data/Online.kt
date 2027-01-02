package io.github.leonardroepcke.maps.data

import io.github.leonardroepcke.maps.BuildConfig
import io.github.leonardroepcke.maps.core.Found
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Tile
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.round
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

private const val TILES = "https://tiles.openfreemap.org/planet"
private const val SEARCH = "https://photon.komoot.io/api/"
private const val ROUTING = "https://valhalla1.openstreetmap.de/route"
private const val VERSION_LIFETIME_MILLIS = 6 * 3600 * 1000L

class Online {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", "MossMaps/${BuildConfig.VERSION_NAME}").build()) }
        .build()
    private var template = ""
    private var templateTime = 0L

    fun tile(tile: Tile): Response = client.newCall(Request.Builder().url(tileUrl(tile)).build()).execute()

    fun regions(): List<Region> = decodeRegions(text(Request.Builder().url(BuildConfig.CATALOGUE).build()))

    fun find(query: String, near: LatLon?): List<Found> {
        val url = SEARCH.toHttpUrl().newBuilder().addQueryParameter("q", query).addQueryParameter("limit", "12")
        near?.let { url.addQueryParameter("lat", coarse(it.lat)).addQueryParameter("lon", coarse(it.lon)) }
        return decodePhoton(text(Request.Builder().url(url.build()).build()))
    }

    fun route(request: RouteRequest): Route? {
        val short = request.copy(from = short(request.from), to = short(request.to))
        val body = encodeRequest(short).toRequestBody("application/json".toMediaType())
        return client.newCall(Request.Builder().url(ROUTING).post(body).build()).execute().use { response ->
            if (response.code >= 500 || response.code == 429) throw IOException("The route server answered ${response.code}")
            decodeRoute(response.body?.string().orEmpty().ifBlank { "{}" }, request.mode, Route.Source.INTERNET)
        }
    }

    private fun coarse(value: Double): String = (round(value * 10) / 10).toString()

    private fun short(point: LatLon) = LatLon(round(point.lat * 1e4) / 1e4, round(point.lon * 1e4) / 1e4)

    private fun text(request: Request): String = client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IOException("The server answered ${response.code}")
        response.body?.string().orEmpty()
    }

    @Synchronized
    private fun tileUrl(tile: Tile): String {
        if (System.currentTimeMillis() - templateTime > VERSION_LIFETIME_MILLIS) {
            template = JSONObject(text(Request.Builder().url(TILES).build())).getJSONArray("tiles").getString(0)
            templateTime = System.currentTimeMillis()
        }
        return template.replace("{z}", "${tile.zoom}").replace("{x}", "${tile.column}").replace("{y}", "${tile.row}")
    }
}
