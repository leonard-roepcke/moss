package io.github.leonardroepcke.maps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Mode
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Route
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.distanceText
import io.github.leonardroepcke.maps.core.durationText
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Radius
import io.github.leonardroepcke.moss.ui.Space
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MapActions(val onLocate: () -> Unit, val onDrive: () -> Unit, val onShare: (Spot) -> Unit, val onPosition: () -> Unit)

@Composable
fun MapOverlay(model: MapsModel, here: LatLon?, pins: List<Pin>, actions: MapActions, onEdges: (top: Int?, bottom: Int?) -> Unit) {
    var edited by remember { mutableStateOf<Pin?>(null) }
    val plan = model.plan
    val spot = model.spot
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(Space.md)) {
        Box(Modifier.align(Alignment.TopCenter).onSizeChanged { onEdges(it.height, null) }) {
            if (plan == null) SearchPill(model) else PlanHead(plan, model)
        }
        Column(Modifier.align(Alignment.BottomCenter).onSizeChanged { onEdges(null, it.height) }, Arrangement.spacedBy(Space.sm)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                Attribution()
                Panel { IconAction(Icons.locate, R.string.locate, Modifier.testTag("locate"), Moss.colors.accent, actions.onLocate) }
            }
            when {
                plan != null -> PlanFoot(plan, model, here, actions)
                spot != null -> SpotCard(spot, model, actions) {
                    edited = pins.firstOrNull { it.id == spot.pinId } ?: Pin(0, spot.name, "", spot.point)
                }
            }
        }
    }
    edited?.let { pin ->
        PinEditor(
            pin,
            pins.map { it.group }.filter(String::isNotBlank).distinct().sorted(),
            { model.savePin(it) },
            { model.removePin(pin.id) },
        ) { edited = null }
    }
}

@Composable
private fun SearchPill(model: MapsModel) {
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable { model.openSearch(Purpose.SHOW) }.testTag("search").heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconAction(Icons.search, R.string.search, color = Moss.colors.muted) { model.openSearch(Purpose.SHOW) }
                Text(
                    stringResource(R.string.search),
                    color = Moss.colors.muted,
                    style = Moss.type.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconAction(Icons.saved, R.string.saved, Modifier.testTag("saved"), Moss.colors.accent, model::openSaved)
        }
    }
}

@Composable
fun Attribution(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val links = LocalUriHandler.current
    Text(
        stringResource(R.string.attribution),
        modifier.clip(RoundedCornerShape(Radius.xs)).background(Moss.colors.background.copy(alpha = 0.8f)).clickable { open = true }
            .padding(horizontal = Space.sm, vertical = Space.xs).testTag("attribution"),
        color = Moss.colors.muted,
        style = Moss.type.labelSmall,
    )
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        modifier = Modifier.exposeTags(),
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(R.string.attribution_title)) },
        text = { Text(stringResource(R.string.attribution_text)) },
        confirmButton = { Action(R.string.close) { open = false } },
        dismissButton = {
            Action(R.string.licence) { links.openUri("https://www.openstreetmap.org/copyright") }
            Action(R.string.fix_map) { links.openUri("https://www.openstreetmap.org/fixthemap") }
        },
    )
}

@Composable
private fun SpotCard(spot: Spot, model: MapsModel, actions: MapActions, onEdit: () -> Unit) {
    Panel(Modifier.fillMaxWidth().testTag("spot-card")) {
        Column(Modifier.padding(start = Space.lg, end = Space.sm, top = Space.sm, bottom = Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        spot.name.ifBlank { stringResource(R.string.dropped_pin) },
                        Modifier.testTag("spot-name"),
                        style = Moss.type.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val point = "%.5f, %.5f".format(java.util.Locale.ROOT, spot.point.lat, spot.point.lon)
                    Text(spot.detail.ifBlank { point }, color = Moss.colors.muted, style = Moss.type.bodyMedium)
                }
                IconAction(Icons.close, R.string.close, color = Moss.colors.muted) { model.choose(null) }
            }
            Row(Modifier.padding(top = Space.sm, end = Space.sm), Arrangement.spacedBy(Space.sm), Alignment.CenterVertically) {
                Button({ model.directions(spot) }, Modifier.weight(1f).testTag("directions")) {
                    val time = model.preview?.let { " · " + durationText(it.seconds) }.orEmpty()
                    Text(stringResource(R.string.directions) + time, maxLines = 1)
                }
                OutlinedButton(onEdit, Modifier.testTag("save-pin")) { Text(
                    stringResource(if (spot.pinId == null) R.string.save else R.string.edit),
                ) }
                Action(R.string.share) { actions.onShare(spot) }
            }
        }
    }
}

@Composable
private fun PinEditor(pin: Pin, groups: List<String>, onSave: (Pin) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf(pin.name) }
    var group by remember { mutableStateOf(pin.group) }
    val fallback = stringResource(R.string.pin)
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.exposeTags(),
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(R.string.edit_pin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                OutlinedTextField(
                    name,
                    { name = it },
                    Modifier.testTag("pin-name"),
                    singleLine = true,
                    label = { Text(stringResource(R.string.name)) },
                )
                OutlinedTextField(
                    group,
                    { group = it },
                    Modifier.testTag("pin-group"),
                    singleLine = true,
                    label = { Text(stringResource(R.string.group_optional)) },
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                ) { groups.take(3).forEach { OutlinedButton({ group = it }) { Text(it, maxLines = 1) } } }
            }
        },
        confirmButton = {
            Action(R.string.save, Modifier.testTag("pin-save")) {
                onSave(pin.copy(name = name.trim().ifBlank { fallback }, group = group.trim()))
                onClose()
            }
        },
        dismissButton = {
            if (pin.id != 0L) {
                Action(R.string.delete, color = Moss.colors.danger) {
                    onDelete()
                    onClose()
                }
            }
            Action(R.string.cancel, onClick = onClose)
        },
    )
}

@Composable
private fun PlanHead(plan: Plan, model: MapsModel) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.sm), Arrangement.spacedBy(Space.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.back, R.string.back, Modifier.testTag("back")) { model.back() }
                Column(Modifier.weight(1f)) {
                    PlanEnd(R.string.from, plan.from?.name ?: stringResource(R.string.my_position), "plan-from") { model.openSearch(Purpose.FROM) }
                    HorizontalDivider(color = Moss.colors.line)
                    PlanEnd(R.string.to, plan.to.name, "plan-to") { model.openSearch(Purpose.TO) }
                }
                IconAction(Icons.swap, R.string.swap, Modifier.testTag("swap"), onClick = model::swap)
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Mode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        mode == plan.mode,
                        { model.choose(mode) },
                        SegmentedButtonDefaults.itemShape(i, Mode.entries.size),
                        Modifier.testTag("mode-${mode.name}"),
                        icon = {},
                    ) {
                        val time = (plan.ways[mode] as? Way.Ready)?.let { durationText(it.route.seconds) }
                        Text(listOfNotNull(stringResource(modeName(mode)), time).joinToString(" · "), style = Moss.type.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanEnd(label: Int, name: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 44.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.padding(end = Space.sm), color = Moss.colors.muted, style = Moss.type.bodySmall)
        Text(name.ifBlank { stringResource(R.string.dropped_pin) }, style = Moss.type.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlanFoot(plan: Plan, model: MapsModel, here: LatLon?, actions: MapActions) {
    Panel(Modifier.fillMaxWidth().testTag("plan")) {
        Column(Modifier.padding(Space.lg), Arrangement.spacedBy(Space.sm)) {
            when (val way = plan.way) {
                is Way.Ready -> RouteSummary(plan, way.route, model, here, actions)
                Way.Loading -> Hint(R.string.calculating)
                Way.Waiting -> {
                    Hint(R.string.waiting_position)
                    Action(R.string.locate, onClick = actions.onPosition)
                }
                Way.None -> Hint(R.string.no_route)
                Way.Failed -> {
                    Hint(R.string.no_route_internet)
                    Action(R.string.retry, onClick = model::calculateOnline)
                }
                Way.Ask -> {
                    Hint(R.string.outside)
                    Button(model::calculateOnline, Modifier.testTag("route-online")) { Text(stringResource(R.string.ask_route)) }
                    Text(stringResource(R.string.ask_route_hint), color = Moss.colors.muted, style = Moss.type.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: Int) = Text(stringResource(text), color = Moss.colors.muted, style = Moss.type.bodyLarge)

@Composable
private fun RouteSummary(plan: Plan, route: Route, model: MapsModel, here: LatLon?, actions: MapActions) {
    var steps by remember { mutableStateOf(false) }
    val arrival = remember(route) { LocalTime.now().plusSeconds(route.seconds.toLong()).format(DateTimeFormatter.ofPattern("HH:mm")) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(durationText(route.seconds), Modifier.testTag("route-time"), style = Moss.type.headlineMedium)
            Text(
                "${distanceText(route.meters)} · ${stringResource(R.string.arrival_at, arrival)}",
                color = Moss.colors.muted,
                style = Moss.type.bodyMedium,
            )
        }
        Action(if (steps) R.string.map else R.string.steps, Modifier.testTag("steps")) { steps = !steps }
    }
    if (steps) StepList(route)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
        if (model.mayStart(here)) Button(actions.onDrive, Modifier.weight(1f).testTag("start")) { Text(stringResource(R.string.start)) }
        OutlinedButton(model::saveTrip, Modifier.testTag("save-route"), enabled = plan.tripId == null) {
            Text(stringResource(if (plan.tripId == null) R.string.save_route else R.string.route_saved))
        }
        if (!model.mayStart(here)) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun StepList(route: Route) {
    LazyColumn(Modifier.heightIn(max = 320.dp).testTag("step-list")) {
        itemsIndexed(route.maneuvers, key = { i, _ -> i }) { i, step ->
            Row(Modifier.padding(vertical = Space.sm), Arrangement.spacedBy(Space.md), Alignment.CenterVertically) {
                TurnIcon(step.turn, Moss.colors.accent, Modifier.size(24.dp))
                Text(step.instruction, Modifier.weight(1f), style = Moss.type.bodyMedium)
                Text(distanceText(route.startOf(i)), color = Moss.colors.muted, style = Moss.type.bodySmall)
            }
        }
    }
}
