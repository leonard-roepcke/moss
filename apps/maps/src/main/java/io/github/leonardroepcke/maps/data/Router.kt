package io.github.leonardroepcke.maps.data

import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Router(private val regions: Regions, private val online: Online, private val mayUseInternet: () -> Boolean) {
    fun onPhone(from: LatLon, to: LatLon): Boolean = regions.covering(from, to) != null

    suspend fun route(request: RouteRequest, mayAsk: Boolean): Route? = withContext(Dispatchers.IO) {
        val region = regions.covering(request.from, request.to)
        when {
            region != null -> region.route(request)
            mayAsk && mayUseInternet() -> runCatching { online.route(request) }.getOrNull()
            else -> null
        }
    }
}
