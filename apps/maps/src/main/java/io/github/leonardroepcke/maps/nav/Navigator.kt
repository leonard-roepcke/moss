package io.github.leonardroepcke.maps.nav

import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.SystemClock
import android.util.Log
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Maneuver
import io.github.leonardroepcke.maps.core.Progress
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Spoken
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.follow
import io.github.leonardroepcke.maps.core.phraseFor
import io.github.leonardroepcke.maps.data.RouteRequest
import io.github.leonardroepcke.maps.data.Router
import io.github.leonardroepcke.maps.data.Settings
import io.github.leonardroepcke.maps.data.Store
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val RETRY_MILLIS = 5000L

data class Trek(
    val route: Route,
    val target: Spot,
    val progress: Progress = Progress(),
    val place: LatLon? = null,
    val speed: Double = 0.0,
    val searching: Boolean = false,
    val stuck: Boolean = false,
    val reroutes: Int = 0,
) {
    val next: Maneuver get() = route.maneuvers[progress.next.coerceIn(0, route.maneuvers.lastIndex)]
    val after: Maneuver? get() = route.maneuvers.getOrNull(progress.next + 1)
    val toNext: Double get() = (route.startOf(progress.next) - progress.along).coerceAtLeast(0.0)
    val metersLeft: Double get() = (route.meters - progress.along).coerceAtLeast(0.0)
    val secondsLeft: Double get() = route.secondsLeft(progress.along)
    val shown: LatLon? get() = if (progress.strayed == 0) route.pointAt(progress.along) else place
    val direction: Double? get() = if (progress.strayed == 0) route.bearingAt(progress.along) else progress.heading

    fun arrivalText(now: LocalTime = LocalTime.now()): String =
        now.plusSeconds(secondsLeft.toLong()).format(DateTimeFormatter.ofPattern("HH:mm"))
}

class Navigator(private val context: Context, private val scope: CoroutineScope, private val router: Router, private val store: Store) {
    private val state = MutableStateFlow<Trek?>(null)
    private val voiceState = MutableStateFlow(Voice.OFF)
    private val speaker = Speaker(context) { voice ->
        voiceState.value = voice
        if (voice == Voice.MISSING) store.changeSettings { it.copy(voice = false) }
    }
    private var spoken = Spoken()
    private var rerouting: Job? = null
    private var lastTry = 0L
    private var lastLocation: Location? = null
    val trek: StateFlow<Trek?> = state.asStateFlow()
    val voice: StateFlow<Voice> = voiceState.asStateFlow()

    fun start(route: Route, target: Spot) {
        rerouting?.cancel()
        spoken = Spoken()
        state.value = Trek(route, target)
        if (store.settings.value.voice) speaker.start()
        say(route.maneuvers.first().now)
        context.startForegroundService(Intent(context, NavigationService::class.java))
    }

    fun stop() {
        rerouting?.cancel()
        state.value = null
        speaker.stop()
        context.stopService(Intent(context, NavigationService::class.java))
    }

    fun setVoice(wanted: Boolean) {
        store.changeSettings { settings: Settings -> settings.copy(voice = wanted) }
        if (wanted) speaker.start() else speaker.stop()
    }

    fun dismissVoiceHint() = voiceState.update { if (it == Voice.MISSING) Voice.OFF else it }

    fun move(location: Location) {
        val trek = state.value ?: return
        if (trek.progress.arrived) return
        val fix = location.fix(lastLocation)
        lastLocation = location
        val progress = follow(trek.route, trek.progress, fix)
        val moved = trek.copy(progress = progress, place = fix.point, speed = fix.speed, stuck = trek.stuck && progress.strayed > 0)
        state.value = moved
        when {
            progress.arrived -> say(moved.route.maneuvers.last().instruction)
            progress.offRoute -> reroute(moved)
            progress.strayed == 0 -> announce(moved)
        }
    }

    private fun announce(trek: Trek) {
        val phrase = phraseFor(trek.route, trek.progress, trek.speed, spoken, germanPhone()) ?: return
        spoken = phrase.spoken
        say(phrase.text)
    }

    private fun say(text: String) {
        if (store.settings.value.voice) speaker.say(text)
    }

    private fun reroute(trek: Trek) {
        val now = SystemClock.elapsedRealtime()
        if (rerouting?.isActive == true || now - lastTry < RETRY_MILLIS) return
        val from = trek.place ?: return
        lastTry = now
        state.value = trek.copy(searching = true)
        rerouting = scope.launch {
            val heading = trek.progress.heading?.toInt()
            val request = RouteRequest(from, trek.target.point, trek.route.mode, heading, germanPhone())
            val route = router.route(request, mayAsk = trek.route.source == Route.Source.INTERNET)
            Log.i("Maps", "New route: ${route != null} in ${SystemClock.elapsedRealtime() - now} ms")
            replace(route)
        }
    }

    private fun replace(route: Route?) {
        if (route == null) {
            state.update { it?.copy(searching = false, stuck = true) }
            return
        }
        spoken = Spoken()
        state.update { it?.copy(
            route = route,
            progress = Progress(heading = it.progress.heading),
            searching = false,
            stuck = false,
            reroutes = it.reroutes + 1,
        ) }
        say(route.maneuvers.first().now)
    }
}
