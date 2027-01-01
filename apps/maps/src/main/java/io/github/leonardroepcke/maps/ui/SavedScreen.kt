package io.github.leonardroepcke.maps.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.maps.core.Mode
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.RegionRow
import io.github.leonardroepcke.maps.core.distanceText
import io.github.leonardroepcke.maps.core.groups
import io.github.leonardroepcke.maps.core.regionRows
import io.github.leonardroepcke.maps.core.sizeText
import io.github.leonardroepcke.maps.data.Download
import io.github.leonardroepcke.maps.data.Downloads
import io.github.leonardroepcke.maps.data.Settings
import io.github.leonardroepcke.maps.data.Trip
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

data class SavedData(
    val pins: List<Pin>,
    val installed: List<Region>,
    val trips: List<Trip>,
    val downloads: Map<String, Download>,
    val settings: Settings,
)

fun modeName(mode: Mode): Int = when (mode) {
    Mode.CAR -> R.string.car
    Mode.BIKE -> R.string.bike
    Mode.FOOT -> R.string.foot
}

@Composable
fun SavedScreen(model: MapsModel, data: SavedData, downloads: Downloads, onSettings: ((Settings) -> Settings) -> Unit, onVoice: (Boolean) -> Unit) {
    val rows = remember(data.installed, model.offered) { regionRows(data.installed, model.offered) }
    val groups = remember(data.pins) { data.pins.groups() }
    Column(Modifier.fillMaxSize().background(Moss.colors.background).safeDrawingPadding()) {
        TopLine(R.string.saved) { model.back() }
        LazyColumn(
            Modifier.fillMaxSize().testTag("saved-list"),
            contentPadding = PaddingValues(start = Space.lg, end = Space.lg, bottom = Space.xl),
        ) {
            pinGroups(groups, model)
            tripRows(data, model, downloads)
            item(key = "places") {
                Heading(R.string.offline_places)
                Text(stringResource(R.string.offline_places_hint), color = Moss.colors.muted, style = Moss.type.bodySmall)
            }
            items(rows, key = { "region-${it.region.id}" }) { row -> RegionEntry(row, data.downloads["region-${row.region.id}"], model, downloads) }
            if (model.catalogueFailed) item(key = "failed") { Entry(
                stringResource(R.string.catalogue_failed),
                "",
            ) { Action(R.string.retry, onClick = model::refreshCatalogue) } }
            item(key = "settings") { SettingRows(data.settings, onSettings, onVoice) }
            item(key = "files") { FileRow(model, data.pins.isNotEmpty()) }
        }
    }
}

private fun LazyListScope.pinGroups(groups: Map<String, List<Pin>>, model: MapsModel) {
    if (groups.isEmpty()) {
        item(key = "no-pins") {
            Heading(R.string.pins)
            Text(stringResource(R.string.no_pins), color = Moss.colors.muted, style = Moss.type.bodyMedium)
        }
    }
    groups.forEach { (group, pins) ->
        item(key = "group-$group") {
            Text(
                group.ifBlank { stringResource(R.string.no_group) },
                Modifier.padding(top = Space.lg, bottom = Space.xs),
                color = Moss.colors.muted,
                style = Moss.type.titleSmall,
            )
        }
        items(pins, key = { "pin-${it.id}" }) { pin ->
            Entry(pin.name, "", Modifier.testTag("pin-${pin.id}"), { model.show(pin) }) { Action(R.string.directions) { model.route(pin) } }
        }
    }
}

private fun LazyListScope.tripRows(data: SavedData, model: MapsModel, downloads: Downloads) {
    if (data.trips.isNotEmpty()) item(key = "routes") { Heading(R.string.routes) }
    items(data.trips, key = { "trip-${it.id}" }) { trip ->
        val download = data.downloads["trip-${trip.id}"]
        val detail = "${stringResource(modeName(trip.route.mode))} · ${distanceText(trip.route.meters)}"
        val state = if (trip.complete || download?.failed == false) "" else " · " + stringResource(R.string.incomplete)
        Entry("${trip.from.name} – ${trip.to.name}", detail + state, Modifier.testTag("trip-${trip.id}"), { model.open(trip) }) {
            if (!trip.complete && download?.failed != false) Action(R.string.retry) { downloads.trip(trip) }
            IconAction(Icons.delete, R.string.delete, color = Moss.colors.muted) { model.removeTrip(trip) }
        }
        if (download?.failed == false) Bar(download.share)
    }
}

@Composable
private fun Bar(share: Float) = LinearProgressIndicator(
    { share },
    Modifier.fillMaxWidth(),
    color = Moss.colors.accent,
    trackColor = Moss.colors.surfaceMuted,
)

@Composable
private fun RegionEntry(row: RegionRow, download: Download?, model: MapsModel, downloads: Downloads) {
    val region = row.region
    val state = when {
        download?.failed == true -> stringResource(R.string.download_failed)
        row.installed -> stringResource(R.string.downloaded)
        else -> sizeText(region.size)
    }
    Entry(region.name, "${region.detail}\n$state", Modifier.testTag("region-${region.id}")) {
        when {
            download?.failed == false -> Action(R.string.cancel, Modifier.testTag("cancel-${region.id}")) { downloads.cancel("region-${region.id}") }
            download != null -> Action(R.string.retry) { downloads.region(region) }
            row.updatable -> Action(R.string.update) { downloads.region(region) }
            !row.installed -> Action(R.string.download, Modifier.testTag("download-${region.id}")) { downloads.region(region) }
        }
        if (row.installed && download == null) {
            IconAction(Icons.delete, R.string.delete, Modifier.testTag("delete-${region.id}"), Moss.colors.muted) { model.removeRegion(region) }
        }
    }
    if (download?.failed == false) Bar(download.share)
}

@Composable
private fun SettingRows(settings: Settings, onSettings: ((Settings) -> Settings) -> Unit, onVoice: (Boolean) -> Unit) {
    Heading(R.string.settings)
    Entry(stringResource(R.string.spoken_directions), "") { Switch(settings.voice, onVoice, Modifier.testTag("voice-setting")) }
    Entry(stringResource(R.string.use_internet), stringResource(R.string.use_internet_hint)) {
        Switch(settings.internet, { wanted -> onSettings { it.copy(internet = wanted) } }, Modifier.testTag("internet-setting"))
    }
}

@Composable
private fun FileRow(model: MapsModel, exportable: Boolean) {
    val files = LocalContext.current.contentResolver
    val read = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importPins { files.openInputStream(uri) }
    }
    val write = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) model.exportPins { files.openOutputStream(uri, "wt") }
    }
    Row {
        Action(R.string.import_pins, Modifier.testTag("import")) { read.launch(arrayOf("*/*")) }
        if (exportable) Action(R.string.export_pins, Modifier.testTag("export")) { write.launch("pins.gpx") }
    }
}
