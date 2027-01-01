package io.github.leonardroepcke.maps.data

import android.content.res.AssetManager
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Tile
import io.github.leonardroepcke.maps.core.tileBox
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

const val TILE_HOST = "moss.invalid"

class TileServer(
    private val regions: Regions,
    private val trips: Trips,
    private val online: Online,
    private val assets: AssetManager,
    private val mayUseInternet: () -> Boolean,
) : Interceptor {
    val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(this).build().apply { dispatcher.maxRequestsPerHost = 20 }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val parts = request.url.pathSegments
        if (request.url.host != TILE_HOST) throw IOException("Unknown map address")
        return when (parts[0]) {
            "fonts" -> answer(request, font(parts[1], parts[2]))
            "tiles" -> tile(request, Tile(parts[1].toInt(), parts[2].toInt(), parts[3].toInt()))
            else -> throw IOException("Unknown map address")
        }
    }

    private fun tile(request: Request, tile: Tile): Response {
        val box = tileBox(tile)
        val touching = regions.installed.value.filter { it.box.touches(box) }
        val whole = touching.firstOrNull { it.box.covers(box) }
        if (whole != null) return answer(request, regions.open(whole).map.tile(tile) ?: ByteArray(0))
        trips.tile(tile)?.let { return answer(request, it) }
        if (mayUseInternet()) runCatching { fromInternet(request, tile) }.getOrNull()?.let { return it }
        val middle = LatLon((box.north + box.south) / 2, (box.west + box.east) / 2)
        val saved = touching.sortedByDescending { middle in it.box }.firstNotNullOfOrNull { regions.open(it).map.tile(tile) }
        return answer(request, saved ?: throw IOException("This part of the map is not on the phone"))
    }

    private fun fromInternet(request: Request, tile: Tile): Response? = online.tile(tile).use { response ->
        if (response.isSuccessful) answer(request, response.body?.bytes() ?: ByteArray(0), response.header("Cache-Control")) else null
    }

    private fun font(name: String, range: String): ByteArray = try {
        assets.open("fonts/$name/$range").use { it.readBytes() }
    } catch (_: IOException) {
        ByteArray(0)
    }

    private fun answer(request: Request, body: ByteArray, lifetime: String? = null): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("Cache-Control", lifetime ?: "max-age=60")
        .body(body.toResponseBody("application/x-protobuf".toMediaType()))
        .build()
}
