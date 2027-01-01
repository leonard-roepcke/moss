package io.github.leonardroepcke.maps.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.maps.core.Found
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Link
import io.github.leonardroepcke.maps.core.Mode
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.merge
import io.github.leonardroepcke.maps.core.metersBetween
import io.github.leonardroepcke.maps.core.put
import io.github.leonardroepcke.maps.core.rankFound
import io.github.leonardroepcke.maps.core.readGpx
import io.github.leonardroepcke.maps.core.without
import io.github.leonardroepcke.maps.core.writeGpx
import io.github.leonardroepcke.maps.data.RouteRequest
import io.github.leonardroepcke.maps.data.Trip
import io.github.leonardroepcke.maps.data.View
import io.github.leonardroepcke.maps.nav.germanPhone
import io.github.leonardroepcke.maps.services
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val KEPT_ROUTES = 24
private const val NEAR_ROUTE_METERS = 150.0

enum class Screen { MAP, SEARCH, SAVED }

enum class Purpose { SHOW, FROM, TO }

sealed interface Way {
    data object Loading : Way

    data object Waiting : Way

    data object Ask : Way

    data object None : Way

    data object Failed : Way

    data class Ready(val route: Route) : Way
}

data class Plan(
    val from: Spot?,
    val to: Spot,
    val mode: Mode,
    val ways: Map<Mode,
    Way> = emptyMap(),
    val online: Boolean = false,
    val tripId: Long? = null,
) {
    val way: Way get() = ways[mode] ?: Way.Loading
    val route: Route? get() = (way as? Way.Ready)?.route
}

data class Hunt(val query: String = "", val found: List<Found> = emptyList(), val done: Boolean = false, val online: Online = Online.OFFERED) {
    enum class Online { OFFERED, LOADING, SHOWN, FAILED }
}

sealed interface Move {
    data class To(val point: LatLon, val zoom: Double = 16.0) : Move

    data class Frame(val points: List<LatLon>) : Move
}

private data class RouteKey(val from: LatLon, val to: LatLon, val mode: Mode)

class MapsModel(application: Application) : AndroidViewModel(application) {
    private val services = application.services
    private val store = services.store
    private val moves = Channel<Move>(Channel.CONFLATED)
    private val known = object : LinkedHashMap<RouteKey, Way>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<RouteKey, Way>) = size > KEPT_ROUTES
    }
    private var hunting: Job? = null
    private var planning: Job? = null
    private var naming: Job? = null
    val move = moves.receiveAsFlow()
    var view: View = store.view()
        private set
    var screen by mutableStateOf(Screen.MAP)
        private set
    var purpose by mutableStateOf(Purpose.SHOW)
        private set
    var spot by mutableStateOf<Spot?>(null)
        private set
    var plan by mutableStateOf<Plan?>(null)
        private set
    var preview by mutableStateOf<Route?>(null)
        private set
    var hunt by mutableStateOf(Hunt())
        private set
    var offered by mutableStateOf(emptyList<Region>())
        private set
    var catalogueFailed by mutableStateOf(false)
        private set
    var message by mutableStateOf<Pair<Int, Array<Any>>?>(null)
        private set

    init {
        viewModelScope.launch {
            offered = withContext(Dispatchers.IO) { store.catalogue() }
        }
    }

    fun say(@StringRes text: Int, vararg values: Any) {
        message = text to arrayOf(*values)
    }

    fun said() {
        message = null
    }

    fun seen(view: View) {
        this.view = view
        store.keepView(view)
    }

    fun openSaved() {
        screen = Screen.SAVED
        refreshCatalogue()
    }

    fun openSearch(wanted: Purpose) {
        purpose = wanted
        hunt = Hunt()
        screen = Screen.SEARCH
    }

    fun back(): Boolean {
        when {
            screen != Screen.MAP -> screen = Screen.MAP
            plan != null -> closePlan()
            spot != null -> choose(null)
            else -> return false
        }
        return true
    }

    fun choose(wanted: Spot?, move: Boolean = false) {
        spot = wanted
        preview = null
        naming?.cancel()
        if (wanted == null) return
        if (move) moves.trySend(Move.To(wanted.point))
        prepare(wanted)
    }

    fun hold(point: LatLon) {
        if (plan != null) return
        choose(Spot("", "", point))
        naming = viewModelScope.launch {
            val near = withContext(Dispatchers.IO) { services.regions.nearest(point) } ?: return@launch
            if (spot?.point == point) spot = Spot(near.spot.name, near.spot.detail, point)
        }
    }

    fun open(link: Link) {
        plan = null
        when (link) {
            is Link.Show -> {
                screen = Screen.MAP
                choose(link.spot, move = true)
            }
            is Link.Find -> {
                openSearch(Purpose.SHOW)
                type(link.query)
            }
        }
    }

    fun type(query: String) {
        hunting?.cancel()
        hunt = hunt.copy(query = query, done = false, online = Hunt.Online.OFFERED)
        if (query.isBlank()) {
            hunt = Hunt()
            return
        }
        hunting = viewModelScope.launch {
            val near = services.positions.point?.takeIf { metersBetween(it, view.center) < 30_000 } ?: view.center
            val found = withContext(Dispatchers.Default) { rankFound(services.regions.find(query), query, near).take(40) }
            hunt = hunt.copy(found = found, done = true)
        }
    }

    fun searchOnline() {
        val query = hunt.query
        hunt = hunt.copy(online = Hunt.Online.LOADING)
        hunting?.cancel()
        hunting = viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { services.online.find(query, view.center) }.getOrNull() }
            hunt = if (found == null) hunt.copy(online = Hunt.Online.FAILED) else hunt.copy(found = found, done = true, online = Hunt.Online.SHOWN)
        }
    }

    fun pick(picked: Spot?) {
        screen = Screen.MAP
        picked?.let(store::remember)
        val current = plan
        when {
            purpose == Purpose.SHOW || current == null -> choose(picked, move = true)
            purpose == Purpose.FROM -> startPlan(current.copy(from = picked, ways = emptyMap(), online = false, tripId = null))
            picked != null -> startPlan(current.copy(to = picked, ways = emptyMap(), online = false, tripId = null))
        }
    }

    fun directions(to: Spot) = startPlan(Plan(null, to, store.settings.value.mode))

    fun swap() {
        val current = plan ?: return
        val from = current.from ?: services.positions.point?.let(::myPosition) ?: return
        startPlan(Plan(current.to, from, current.mode))
    }

    fun choose(mode: Mode) {
        val current = plan ?: return
        store.changeSettings { it.copy(mode = mode) }
        plan = current.copy(mode = mode)
        if (current.ways[mode] == null || current.ways[mode] == Way.Ask) calculate(current.copy(mode = mode))
        frame()
    }

    fun calculateOnline() {
        val current = plan ?: return
        calculate(current.copy(online = true, ways = emptyMap()))
    }

    fun closePlan() {
        planning?.cancel()
        plan = null
        spot?.let(::prepare)
    }

    fun retryPosition() {
        plan?.takeIf { it.way == Way.Waiting || it.from == null }?.let(::calculate)
    }

    fun open(trip: Trip) {
        planning?.cancel()
        screen = Screen.MAP
        spot = null
        plan = Plan(trip.from, trip.to, trip.route.mode, mapOf(trip.route.mode to Way.Ready(trip.route)), tripId = trip.id)
        frame()
    }

    fun mayStart(point: LatLon?): Boolean {
        val current = plan ?: return false
        val route = current.route ?: return false
        if (current.from == null) return true
        val here = point ?: return false
        return route.points.any { metersBetween(it, here) < NEAR_ROUTE_METERS }
    }

    fun drive() {
        val current = plan ?: return
        services.navigator.start(current.route ?: return, current.to)
    }

    fun saveTrip() {
        val current = plan ?: return
        val route = current.route ?: return
        val from = current.from ?: myPosition(route.points.first())
        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) { services.trips.add(from, current.to, route) }
            plan = plan?.copy(tripId = id)
            val onPhone = services.router.onPhone(route.points.first(), route.points.last())
            if (onPhone) return@launch withContext(Dispatchers.IO) { services.trips.finish(id) }
            services.trips.all.value.firstOrNull { it.id == id }?.let(services.downloads::trip)
        }
    }

    fun removeTrip(trip: Trip) {
        services.downloads.cancel("trip-${trip.id}")
        viewModelScope.launch(Dispatchers.IO) { services.trips.remove(trip.id) }
    }

    fun removeRegion(region: Region) {
        known.clear()
        viewModelScope.launch(Dispatchers.IO) { services.regions.remove(region.id) }
    }

    fun show(pin: Pin) {
        plan = null
        screen = Screen.MAP
        choose(pin.spot(), move = true)
    }

    fun route(pin: Pin) {
        screen = Screen.MAP
        spot = pin.spot()
        directions(pin.spot())
    }

    fun savePin(pin: Pin) {
        store.changePins { it.put(pin) }
        val saved = store.pins.value.lastOrNull { it.point == pin.point && it.name == pin.name } ?: return
        if (spot != null) spot = saved.spot()
    }

    fun removePin(id: Long) {
        store.changePins { it.without(id) }
        spot = spot?.copy(pinId = null)
    }

    fun importPins(open: () -> InputStream?) {
        viewModelScope.launch {
            val pins = withContext(Dispatchers.IO) { runCatching { open()?.use(::readGpx) }.getOrNull().orEmpty() }
            if (pins.isEmpty()) return@launch say(R.string.import_failed)
            val before = store.pins.value.size
            store.changePins { it.merge(pins) }
            say(R.string.imported, store.pins.value.size - before)
            screen = Screen.MAP
            moves.trySend(Move.Frame(pins.map { it.point }))
        }
    }

    fun exportPins(open: () -> OutputStream?) {
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching { open()?.use { it.write(writeGpx(store.pins.value).encodeToByteArray()) } != null }.getOrDefault(false)
            }
            if (done) say(R.string.exported)
        }
    }

    fun refreshCatalogue() {
        if (!services.connected()) return
        viewModelScope.launch {
            val fresh = withContext(Dispatchers.IO) { runCatching { services.online.regions().also(store::keepCatalogue) }.getOrNull() }
            catalogueFailed = fresh == null
            if (fresh != null) offered = fresh
        }
    }

    private fun myPosition(point: LatLon) = Spot(getApplication<Application>().getString(R.string.my_position), "", point)

    private fun prepare(target: Spot) {
        val from = services.positions.point ?: return
        val mode = store.settings.value.mode
        if (plan != null || !services.router.onPhone(from, target.point)) return
        planning?.cancel()
        planning = viewModelScope.launch { preview = (find(from, target.point, mode, online = false) as? Way.Ready)?.route }
    }

    private fun startPlan(wanted: Plan) {
        plan = wanted
        calculate(wanted)
    }

    private fun calculate(wanted: Plan) {
        planning?.cancel()
        val here = services.positions.point
        if (wanted.from == null && here == null) plan = wanted.copy(ways = Mode.entries.associateWith { Way.Waiting })
        planning = viewModelScope.launch {
            val from = wanted.from?.point ?: here ?: services.positions.current.filterNotNull().first().let { LatLon(it.latitude, it.longitude) }
            val onPhone = services.router.onPhone(from, wanted.to.point)
            plan = wanted.copy(ways = if (onPhone || wanted.online) emptyMap() else Mode.entries.associateWith { Way.Ask })
            if (!onPhone && !wanted.online) return@launch
            val modes = if (onPhone) listOf(wanted.mode) + (Mode.entries - wanted.mode) else listOf(wanted.mode)
            modes.forEach { mode ->
                val way = find(from, wanted.to.point, mode, wanted.online)
                plan = plan?.let { it.copy(ways = it.ways + (mode to way)) }
                if (mode == plan?.mode) frame()
            }
        }
    }

    private suspend fun find(from: LatLon, to: LatLon, mode: Mode, online: Boolean): Way {
        val key = RouteKey(from, to, mode)
        known[key]?.let { return it }
        val route = services.router.route(RouteRequest(from, to, mode, german = germanPhone()), mayAsk = online)
        val way = if (route != null) Way.Ready(route) else if (online) Way.Failed else Way.None
        if (way != Way.Failed) known[key] = way
        return way
    }

    private fun frame() {
        plan?.route?.let { moves.trySend(Move.Frame(it.points)) }
    }
}
