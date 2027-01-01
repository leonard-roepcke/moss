package io.github.leonardroepcke.maps.nav

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import io.github.leonardroepcke.maps.core.Fix
import io.github.leonardroepcke.maps.core.LatLon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val GPS_TRUST_MILLIS = 12_000L

fun Location.fix(before: Location? = null) = Fix(
    LatLon(latitude, longitude),
    if (hasAccuracy()) accuracy.toDouble() else 10.0,
    if (hasSpeed()) speed.toDouble() else before?.let(::speedSince) ?: 0.0,
)

private fun Location.speedSince(before: Location): Double {
    val seconds = (elapsedRealtimeNanos - before.elapsedRealtimeNanos) / 1e9
    return if (seconds < 0.2) 0.0 else distanceTo(before) / seconds
}

fun usable(known: Location?, fresh: Location): Boolean {
    val better = fresh.provider == LocationManager.GPS_PROVIDER || known == null || known.provider != LocationManager.GPS_PROVIDER
    return better || fresh.elapsedRealtimeNanos - (known?.elapsedRealtimeNanos ?: 0) > GPS_TRUST_MILLIS * 1_000_000
}

class Positions(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val state = MutableStateFlow<Location?>(null)
    private val users = mutableSetOf<String>()
    val current: StateFlow<Location?> = state.asStateFlow()
    val point: LatLon? get() = state.value?.let { LatLon(it.latitude, it.longitude) }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (usable(state.value, location)) state.value = location
        }

        override fun onProviderEnabled(provider: String) = Unit

        override fun onProviderDisabled(provider: String) = Unit

        @Deprecated("Needed below Android 10")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    fun allowed(precise: Boolean = false): Boolean {
        val permissions = listOfNotNull(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION.takeIf { !precise })
        return permissions.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    fun switchedOn(): Boolean = manager.isLocationEnabled

    @SuppressLint("MissingPermission")
    fun start(user: String) {
        if (!allowed()) return
        val first = users.isEmpty()
        users += user
        if (!first && user in running) return
        running = users.toSet()
        manager.removeUpdates(listener)
        val providers = manager.allProviders.filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }
            .filter { it != LocationManager.GPS_PROVIDER || allowed(precise = true) }
        providers.forEach { provider ->
            manager.getLastKnownLocation(provider)?.takeIf { fresh(it) && usable(state.value, it) }?.let { state.value = it }
            manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
        }
    }

    fun stop(user: String) {
        users -= user
        running = users.toSet()
        if (users.isEmpty()) manager.removeUpdates(listener)
    }

    private var running = emptySet<String>()

    private fun fresh(location: Location) = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos < 600_000_000_000
}
