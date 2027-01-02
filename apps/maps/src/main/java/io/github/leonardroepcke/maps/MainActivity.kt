package io.github.leonardroepcke.maps

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.geoLink
import io.github.leonardroepcke.maps.core.parseLink
import io.github.leonardroepcke.maps.core.parseShared
import io.github.leonardroepcke.maps.data.View
import io.github.leonardroepcke.maps.nav.Trek
import io.github.leonardroepcke.maps.ui.DriveActions
import io.github.leonardroepcke.maps.ui.DriveOverlay
import io.github.leonardroepcke.maps.ui.Edges
import io.github.leonardroepcke.maps.ui.MapActions
import io.github.leonardroepcke.maps.ui.MapOverlay
import io.github.leonardroepcke.maps.ui.MapStage
import io.github.leonardroepcke.maps.ui.MapsModel
import io.github.leonardroepcke.maps.ui.Move
import io.github.leonardroepcke.maps.ui.SavedData
import io.github.leonardroepcke.maps.ui.SavedScreen
import io.github.leonardroepcke.maps.ui.Screen
import io.github.leonardroepcke.maps.ui.SearchData
import io.github.leonardroepcke.maps.ui.SearchScreen
import io.github.leonardroepcke.maps.ui.StageEvents
import io.github.leonardroepcke.maps.ui.VoiceHint
import io.github.leonardroepcke.maps.nav.Voice
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossTheme

private const val USER = "screen"

class MainActivity : ComponentActivity() {
    private val model by viewModels<MapsModel>()
    private var following by mutableStateOf(true)
    private var afterPermission: (() -> Unit)? = null
    private lateinit var stage: MapStage
    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers.values.any { it }) {
            services.positions.start(USER)
            afterPermission?.invoke()
        } else {
            model.say(R.string.location_refused)
        }
        afterPermission = null
    }
    private val askNotices = registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.drive() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        stage = MapStage(this, model.view, events)
        if (savedInstanceState == null) read(intent)
        setContent { MossTheme { MapsRoot() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    override fun onStart() {
        super.onStart()
        stage.view.onStart()
        services.positions.start(USER)
    }

    override fun onResume() {
        super.onResume()
        stage.view.onResume()
    }

    override fun onPause() {
        stage.view.onPause()
        super.onPause()
    }

    override fun onStop() {
        services.positions.stop(USER)
        stage.view.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        stage.view.onDestroy()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

    @Deprecated("Needed by the map view")
    override fun onLowMemory() {
        super.onLowMemory()
        stage.view.onLowMemory()
    }

    private val events = object : StageEvents {
        override fun onSpot(spot: Spot) {
            if (model.plan == null) model.choose(spot)
        }

        override fun onEmpty() {
            if (model.plan == null) model.choose(null)
        }

        override fun onHold(point: LatLon) = model.hold(point)

        override fun onView(view: View) = model.seen(view)

        override fun onFollow(following: Boolean) {
            this@MainActivity.following = following
        }
    }

    private fun read(intent: Intent) {
        if (services.navigator.trek.value != null) return
        val uri = intent.data
        if (intent.action == Intent.ACTION_VIEW && uri?.scheme == "content") return model.importPins { contentResolver.openInputStream(uri) }
        val link = when (intent.action) {
            Intent.ACTION_VIEW -> uri?.toString()?.let(::parseLink)
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::parseShared)
            else -> return
        }
        if (link == null) model.say(R.string.no_link) else model.open(link)
    }

    private fun withLocation(precise: Boolean = false, work: () -> Unit) {
        val positions = services.positions
        when {
            !positions.allowed(precise) -> {
                afterPermission = { if (positions.allowed(precise)) work() else model.say(R.string.location_precise) }
                askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            !positions.switchedOn() -> model.say(R.string.location_off)
            else -> work()
        }
    }

    private fun locate() = withLocation {
        services.positions.start(USER)
        model.retryPosition()
        services.positions.point?.let(stage::goTo) ?: model.say(R.string.waiting_position)
    }

    private fun drive() = withLocation(precise = true) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotices.launch(Manifest.permission.POST_NOTIFICATIONS) else model.drive()
    }

    private fun share(spot: Spot) {
        val text = listOf(spot.name, geoLink(spot)).filter(String::isNotBlank).joinToString("\n")
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    private fun openVoiceSettings() {
        services.navigator.dismissVoiceHint()
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
        }
    }

    private val mapActions = MapActions(::locate, ::drive, ::share) { locate() }
    private val driveActions by lazy {
        DriveActions(
            onStop = { services.navigator.stop().also { model.closePlan() } },
            onVoice = services.navigator::setVoice,
            onRecenter = { stage.follow(true) },
            onVoiceSettings = ::openVoiceSettings,
            onVoiceClosed = services.navigator::dismissVoiceHint,
        )
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun MapsRoot() {
        val trek by services.navigator.trek.collectAsStateWithLifecycle()
        val place by services.positions.current.collectAsStateWithLifecycle()
        Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
            AndroidView({ stage.view }, Modifier.fillMaxSize())
            MapContent(trek, place)
            val driving = trek
            if (driving == null) Browsing(place) else Driving(driving)
            Messages(Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
        }
    }

    @Composable
    private fun MapContent(trek: Trek?, place: Location?) {
        val colors = Moss.colors
        val pins by services.store.pins.collectAsStateWithLifecycle()
        LaunchedEffect(colors) { stage.paint(colors) }
        LaunchedEffect(pins) { stage.showPins(pins) }
        LaunchedEffect(trek?.target, model.plan?.to, model.spot) {
            stage.showTarget((trek?.target ?: model.plan?.to ?: model.spot?.takeIf { it.pinId == null })?.point)
        }
        LaunchedEffect(trek?.route, model.plan?.route) { stage.showRoute(trek?.route ?: model.plan?.route) }
        LaunchedEffect(trek?.shown, trek?.direction, place) { stage.showPlace(shownPlace(trek, place)) }
        LaunchedEffect(trek == null) {
            stage.follow(trek != null)
            keepScreen(trek != null)
        }
    }

    private fun shownPlace(trek: Trek?, place: Location?): Location? {
        val shown = trek?.shown ?: return place
        return Location(place ?: return null).apply {
            latitude = shown.lat
            longitude = shown.lon
            trek.direction?.let { bearing = it.toFloat() }
        }
    }

    private fun keepScreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setShowWhenLocked(on)
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Composable
    private fun Driving(trek: Trek) {
        val voice by services.navigator.voice.collectAsStateWithLifecycle()
        DriveOverlay(trek, voice, following, driveActions)
    }

    @Composable
    private fun Browsing(place: Location?) {
        val pins by services.store.pins.collectAsStateWithLifecycle()
        val settings by services.store.settings.collectAsStateWithLifecycle()
        val voice by services.navigator.voice.collectAsStateWithLifecycle()
        val here = place?.let { LatLon(it.latitude, it.longitude) }
        BackHandler(model.screen != Screen.MAP || model.plan != null || model.spot != null) { model.back() }
        Framed(here)
        when (model.screen) {
            Screen.MAP -> Unit
            Screen.SEARCH -> {
                val recents by services.store.recents.collectAsStateWithLifecycle()
                SearchScreen(model, SearchData(pins, recents, here, settings.internet))
            }
            Screen.SAVED -> {
                val installed by services.regions.installed.collectAsStateWithLifecycle()
                val trips by services.trips.all.collectAsStateWithLifecycle()
                val downloads by services.downloads.all.collectAsStateWithLifecycle()
                SavedScreen(
                    model,
                    SavedData(pins, installed, trips, downloads, settings),
                    services.downloads,
                    services.store::changeSettings,
                ) { wanted ->
                    services.navigator.setVoice(wanted)
                }
            }
        }
        if (voice == Voice.MISSING) VoiceHint(driveActions)
    }

    @Composable
    private fun Framed(here: LatLon?) {
        val density = LocalDensity.current
        val insets = WindowInsets.safeDrawing
        val pins by services.store.pins.collectAsStateWithLifecycle()
        val heights = remember { IntArray(2) }
        MapOverlay(model, here, pins, mapActions) { top, bottom ->
            top?.let { heights[0] = it }
            bottom?.let { heights[1] = it }
            top?.let { stage.compassBelow(insets.getTop(density) + it + with(density) { 28 * this.density }.toInt()) }
        }
        LaunchedEffect(Unit) {
            model.move.collect { move ->
                when (move) {
                    is Move.To -> stage.goTo(move.point, move.zoom)
                    is Move.Frame -> {
                        kotlinx.coroutines.delay(60)
                        stage.frame(move.points, Edges(top = heights[0] + insets.getTop(density), bottom = heights[1] + insets.getBottom(density)))
                    }
                }
            }
        }
    }

    @Composable
    private fun Messages(modifier: Modifier) {
        val host = remember { SnackbarHostState() }
        val message = model.message
        LaunchedEffect(message) {
            val (text, values) = message ?: return@LaunchedEffect
            host.showSnackbar(getString(text, *values))
            model.said()
        }
        SnackbarHost(host, modifier)
    }
}
