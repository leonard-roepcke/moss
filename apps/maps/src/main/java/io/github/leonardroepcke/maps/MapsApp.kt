package io.github.leonardroepcke.maps

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import io.github.leonardroepcke.maps.data.Downloads
import io.github.leonardroepcke.maps.data.Online
import io.github.leonardroepcke.maps.data.Regions
import io.github.leonardroepcke.maps.data.Router
import io.github.leonardroepcke.maps.data.Store
import io.github.leonardroepcke.maps.data.TileServer
import io.github.leonardroepcke.maps.data.Trips
import io.github.leonardroepcke.maps.nav.Navigator
import io.github.leonardroepcke.maps.nav.Positions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.WellKnownTileServer
import org.maplibre.android.module.http.HttpRequestUtil

class Services(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val store = Store(context, scope)
    val regions = Regions(context)
    val trips = Trips(context)
    val online = Online()
    val router = Router(regions, online, ::connected)
    val downloads = Downloads(context, scope, regions, trips, online)
    val positions = Positions(context)
    val navigator = Navigator(context, scope, router, store)
    val tiles = TileServer(regions, trips, online, context.assets, ::connected)

    fun connected(): Boolean = store.settings.value.internet && connectivity.activeNetwork != null
}

class MapsApp : Application() {
    lateinit var services: Services
        private set

    override fun onCreate() {
        super.onCreate()
        services = Services(this)
        MapLibre.getInstance(this, null, WellKnownTileServer.MapLibre)
        HttpRequestUtil.setOkHttpClient(services.tiles.client)
        MapLibre.setConnected(true)
        services.scope.launch(Dispatchers.IO) {
            services.trips.load()
            services.regions.covering(services.store.view().center)?.warmUp()
        }
    }
}

val Context.services: Services get() = (applicationContext as MapsApp).services
