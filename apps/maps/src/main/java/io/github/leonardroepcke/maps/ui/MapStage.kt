package io.github.leonardroepcke.maps.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.location.Location
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.maps.core.Box
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.boxOf
import io.github.leonardroepcke.maps.data.View
import io.github.leonardroepcke.moss.ui.MossColors
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val DRIVE_TILT = 52.0
private const val MOVE_MILLIS = 450

data class Edges(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

interface StageEvents {
    fun onSpot(spot: Spot)

    fun onEmpty()

    fun onHold(point: LatLon)

    fun onView(view: View)

    fun onFollow(following: Boolean)
}

private fun LatLon.latLng() = LatLng(lat, lon)

private fun LatLon.position(): Point = Point.fromLngLat(lon, lat)

@SuppressLint("MissingPermission")
class MapStage(private val context: Context, start: View, private val events: StageEvents) {
    val view: MapView = MapView(
        context,
        MapLibreMapOptions.createFromAttributes(context)
            .camera(CameraPosition.Builder().target(start.center.latLng()).zoom(start.zoom).build())
            .logoEnabled(false).attributionEnabled(false).compassEnabled(true).textureMode(false).maxPitchPreference(60.0)
            .foregroundLoadColor(context.getColor(io.github.leonardroepcke.moss.ui.R.color.moss_background)),
    )
    private val density = context.resources.displayMetrics.density
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var colors: MossColors? = null
    private var pins: List<Pin> = emptyList()
    private var target: LatLon? = null
    private var route: Route? = null
    private var place: Location? = null
    private var driving = false
    private var edges = Edges()
    private var waiting: ((MapLibreMap) -> Unit)? = null

    init {
        view.onCreate(null)
        view.getMapAsync { ready ->
            map = ready
            ready.addOnMapClickListener(::tapped)
            ready.addOnMapLongClickListener { point -> true.also { if (!driving) events.onHold(LatLon(point.latitude, point.longitude)) } }
            ready.addOnCameraIdleListener {
                val camera = ready.cameraPosition
                camera.target?.let { if (!driving) events.onView(View(LatLon(it.latitude, it.longitude), camera.zoom)) }
            }
            colors?.let(::load)
            waiting?.invoke(ready)
            waiting = null
        }
    }

    fun paint(wanted: MossColors) {
        if (wanted == colors) return
        colors = wanted
        if (map != null) load(wanted)
    }

    fun showPins(wanted: List<Pin>) {
        pins = wanted
        source("pins")?.setGeoJson(
            FeatureCollection.fromFeatures(
                wanted.map { pin ->
                    Feature.fromGeometry(pin.point.position()).apply {
                        addStringProperty("name", pin.name)
                        addNumberProperty("id", pin.id)
                    }
                },
            ),
        )
    }

    fun showTarget(point: LatLon?) {
        target = point
        source("target")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(point?.let { Feature.fromGeometry(it.position()) })))
    }

    fun showRoute(wanted: Route?) {
        if (route === wanted && wanted != null) return
        route = wanted
        drawRoute()
    }

    fun showPlace(location: Location?) {
        place = location ?: return
        val component = map?.locationComponent ?: return
        if (style == null || !component.isLocationComponentActivated) return
        if (!component.isLocationComponentEnabled) component.isLocationComponentEnabled = true
        component.forceLocationUpdate(location)
    }

    fun follow(drive: Boolean) {
        driving = drive
        map?.uiSettings?.isCompassEnabled = !drive
        val component = map?.locationComponent?.takeIf { style != null && it.isLocationComponentActivated && it.isLocationComponentEnabled } ?: return
        component.renderMode = if (drive) RenderMode.GPS else RenderMode.NORMAL
        if (!drive) {
            component.cameraMode = CameraMode.NONE
            map?.easeCamera(
                CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().tilt(0.0).bearing(0.0).padding(NO_PADDING).build()),
                MOVE_MILLIS,
            )
            return
        }
        component.setCameraMode(CameraMode.TRACKING_GPS, MOVE_MILLIS.toLong(), 17.2, null, DRIVE_TILT, null)
        component.paddingWhileTracking(doubleArrayOf(0.0, view.height * 0.38, 0.0, 0.0))
        events.onFollow(true)
    }

    fun goTo(point: LatLon, zoom: Double = 16.0) = whenReady { ready ->
        val wanted = maxOf(zoom, ready.cameraPosition.zoom).coerceAtMost(18.0)
        ready.animateCamera(CameraUpdateFactory.newLatLngZoom(point.latLng(), wanted), MOVE_MILLIS)
    }

    fun frame(points: List<LatLon>, room: Edges = edges) = whenReady { ready ->
        edges = room
        val box: Box = boxOf(points)
        val bounds = LatLngBounds.from(box.north + 0.0004, box.east + 0.0004, box.south - 0.0004, box.west - 0.0004)
        val gap = (32 * density).toInt()
        val update = CameraUpdateFactory.newLatLngBounds(bounds, room.left + gap, room.top + gap, room.right + gap, room.bottom + gap)
        ready.animateCamera(update, MOVE_MILLIS)
    }

    fun compassBelow(top: Int) = whenReady { it.uiSettings.setCompassMargins(0, top, (16 * density).toInt(), 0) }

    private fun whenReady(work: (MapLibreMap) -> Unit) {
        val ready = map
        if (ready == null) waiting = work else work(ready)
    }

    private fun source(id: String): GeoJsonSource? = style?.getSourceAs(id)

    private fun load(wanted: MossColors) {
        style = null
        map?.uiSettings?.setCompassImage(compass(wanted).toDrawable(context.resources))
        map?.setStyle(Style.Builder().fromJson(mapStyle(wanted))) { loaded ->
            style = loaded
            addLayers(loaded, wanted)
            startLocation(loaded, wanted)
            showPins(pins)
            showTarget(target)
            drawRoute()
            showPlace(place)
            if (driving) follow(true)
        }
    }

    private fun drawRoute() {
        val line = route?.let { Feature.fromGeometry(LineString.fromLngLats(it.points.map(LatLon::position))) }
        source("route")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(line)))
    }

    private fun addLayers(loaded: Style, wanted: MossColors) {
        listOf("route", "pins", "target").forEach { loaded.addSource(GeoJsonSource(it)) }
        loaded.addImage("marker", marker(wanted))
        val shape = arrayOf(PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND))
        fun width(extra: Float) = PropertyFactory.lineWidth(
            Expression.interpolate(
                Expression.exponential(1.4f),
                Expression.zoom(),
                Expression.stop(8, 4 + extra),
                Expression.stop(18, 14 + extra * 2),
            ),
        )
        val edge = LineLayer("route-edge", "route").withProperties(*shape, width(2.5f), PropertyFactory.lineColor(wanted.surface.toArgb()))
        val line = LineLayer("route-line", "route").withProperties(*shape, width(0f), PropertyFactory.lineColor(wanted.info.toArgb()))
        loaded.addLayerBelow(edge, "number")
        loaded.addLayerBelow(line, "number")
        loaded.addLayer(
            CircleLayer("pin-dot", "pins").withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor(wanted.accent.toArgb()),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor(wanted.surface.toArgb()),
            ),
        )
        loaded.addLayer(
            SymbolLayer("pin-name", "pins").withProperties(
                PropertyFactory.textField(Expression.get("name")),
                PropertyFactory.textFont(arrayOf("Bold")),
                PropertyFactory.textSize(12f),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
                PropertyFactory.textColor(wanted.ink.toArgb()),
                PropertyFactory.textHaloColor(wanted.background.toArgb()),
                PropertyFactory.textHaloWidth(1.6f),
            ),
        )
        loaded.addLayer(
            SymbolLayer("target-mark", "target").withProperties(
                PropertyFactory.iconImage("marker"),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconAllowOverlap(true),
            ),
        )
    }

    private fun startLocation(loaded: Style, wanted: MossColors) {
        val component = map?.locationComponent ?: return
        val look = LocationComponentOptions.builder(context)
            .foregroundDrawable(R.drawable.ic_dot).foregroundTintColor(wanted.info.toArgb())
            .backgroundTintColor(wanted.surface.toArgb())
            .gpsDrawable(R.drawable.ic_heading)
            .accuracyColor(wanted.info.toArgb()).accuracyAlpha(0.14f)
            .enableStaleState(false).trackingGesturesManagement(true).compassAnimationEnabled(false)
            .build()
        component.activateLocationComponent(
            LocationComponentActivationOptions.builder(context, loaded).locationComponentOptions(look).useDefaultLocationEngine(false).build(),
        )
        component.renderMode = RenderMode.NORMAL
        component.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
            override fun onCameraTrackingDismissed() = events.onFollow(false)

            override fun onCameraTrackingChanged(mode: Int) = Unit
        })
    }

    private fun tapped(point: LatLng): Boolean {
        val ready = map ?: return false
        if (driving) return false
        val screen = ready.projection.toScreenLocation(point)
        val pin = near(ready, screen, 22, "pin-dot", "pin-name")?.let { hit -> pins.firstOrNull { it.id == hit.getNumberProperty("id")?.toLong() } }
        val spot = pin?.spot() ?: near(ready, screen, 14, "spot", "spot-dot", "city", "town", "village")?.let(::spotOf)
        if (spot != null) events.onSpot(spot) else events.onEmpty()
        return true
    }

    private fun near(ready: MapLibreMap, screen: PointF, reach: Int, vararg layers: String): Feature? {
        val size = reach * density
        return ready.queryRenderedFeatures(RectF(screen.x - size, screen.y - size, screen.x + size, screen.y + size), *layers).firstOrNull()
    }

    private fun spotOf(feature: Feature): Spot? {
        val point = feature.geometry() as? Point ?: return null
        val key = listOf("name:latin", "name").firstOrNull(feature::hasNonNullValueForProperty)
        return key?.let(feature::getStringProperty)?.let { Spot(it, "", LatLon(point.latitude(), point.longitude())) }
    }

    private fun compass(wanted: MossColors): Bitmap {
        val size = 44 * density
        val middle = size / 2
        val bitmap = Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888)
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        fun needle(tip: Float) = Path().apply {
            moveTo(middle, middle + tip)
            lineTo(middle - size * 0.1f, middle)
            lineTo(middle + size * 0.1f, middle)
            close()
        }
        Canvas(bitmap).run {
            drawCircle(middle, middle, middle, brush.apply { color = wanted.surface.toArgb() })
            drawPath(needle(-size * 0.3f), brush.apply { color = wanted.danger.toArgb() })
            drawPath(needle(size * 0.3f), brush.apply { color = wanted.muted.toArgb() })
        }
        return bitmap
    }

    private fun marker(wanted: MossColors): Bitmap {
        val unit = density
        val bitmap = Bitmap.createBitmap((34 * unit).toInt(), (44 * unit).toInt(), Bitmap.Config.ARGB_8888)
        val drop = Path().apply {
            moveTo(17 * unit, 42 * unit)
            cubicTo(13 * unit, 33 * unit, 3 * unit, 27 * unit, 3 * unit, 16 * unit)
            arcTo(RectF(3 * unit, 2 * unit, 31 * unit, 30 * unit), 180f, 180f)
            cubicTo(31 * unit, 27 * unit, 21 * unit, 33 * unit, 17 * unit, 42 * unit)
            close()
        }
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(bitmap).run {
            drawPath(drop, brush.apply { color = wanted.danger.toArgb() })
            drawCircle(17 * unit, 16 * unit, 5.5f * unit, brush.apply { color = wanted.surface.toArgb() })
            drawPath(drop, brush.apply { style = Paint.Style.STROKE; strokeWidth = 2 * unit })
        }
        return bitmap
    }

    private companion object {
        val NO_PADDING = doubleArrayOf(0.0, 0.0, 0.0, 0.0)
    }
}
