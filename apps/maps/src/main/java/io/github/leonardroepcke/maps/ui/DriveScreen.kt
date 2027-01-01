package io.github.leonardroepcke.maps.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.maps.core.distanceText
import io.github.leonardroepcke.maps.core.durationText
import io.github.leonardroepcke.maps.nav.Trek
import io.github.leonardroepcke.maps.nav.Voice
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

class DriveActions(
    val onStop: () -> Unit,
    val onVoice: (Boolean) -> Unit,
    val onRecenter: () -> Unit,
    val onVoiceSettings: () -> Unit,
    val onVoiceClosed: () -> Unit,
)

@Composable
fun DriveOverlay(trek: Trek, voice: Voice, following: Boolean, actions: DriveActions) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(Space.md)) {
        Banner(trek, Modifier.align(Alignment.TopCenter))
        Column(Modifier.align(Alignment.BottomCenter), Arrangement.spacedBy(Space.sm)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                Attribution()
                if (!following && !trek.progress.arrived) Button(
                    actions.onRecenter,
                    Modifier.testTag("recenter"),
                ) { Text(stringResource(R.string.recenter)) }
            }
            Foot(trek, voice, actions)
        }
    }
    if (voice == Voice.MISSING) VoiceHint(actions)
}

@Composable
private fun Banner(trek: Trek, modifier: Modifier) {
    val off = trek.progress.strayed > 0 && (trek.searching || trek.stuck)
    Panel(modifier.fillMaxWidth().testTag("banner"), if (off) Moss.colors.warning else Moss.colors.accent) {
        Row(Modifier.padding(Space.lg), Arrangement.spacedBy(Space.lg), Alignment.CenterVertically) {
            val color = Moss.colors.onAccent
            when {
                trek.progress.arrived -> {
                    TurnIcon(trek.route.maneuvers.last().turn, color, Modifier.size(44.dp))
                    Text(stringResource(R.string.arrived), Modifier.testTag("arrived"), color, style = Moss.type.headlineSmall)
                }
                trek.place == null -> Text(stringResource(R.string.no_signal), color = color, style = Moss.type.headlineSmall)
                off -> Text(
                    stringResource(if (trek.searching) R.string.rerouting else R.string.off_route),
                    Modifier.testTag("off-route"),
                    color,
                    style = Moss.type.headlineSmall,
                )
                else -> NextTurn(trek)
            }
        }
    }
}

@Composable
private fun NextTurn(trek: Trek) {
    val color = Moss.colors.onAccent
    val next = trek.next
    TurnIcon(next.turn, color, Modifier.size(56.dp))
    Column {
        Text(distanceText(trek.toNext), Modifier.testTag("next-distance"), color, style = Moss.type.displaySmall)
        val exit = if (next.turn.exit > 0) "${next.turn.exit}. " else ""
        Text(
            exit + next.street.ifBlank { next.instruction.trimEnd('.') },
            Modifier.testTag("next-street"),
            color,
            style = Moss.type.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val after = trek.after
        if (after != null && trek.route.startOf(trek.progress.next + 1) - trek.route.startOf(trek.progress.next) < 150) {
            Row(Modifier.padding(top = Space.xs), Arrangement.spacedBy(Space.xs), Alignment.CenterVertically) {
                Text(stringResource(R.string.then), color = color, style = Moss.type.bodyMedium)
                TurnIcon(after.turn, color, Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun Foot(trek: Trek, voice: Voice, actions: DriveActions) {
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(Space.lg), Arrangement.spacedBy(Space.sm), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (trek.progress.arrived) {
                    Text(trek.target.name.ifBlank { stringResource(R.string.dropped_pin) }, style = Moss.type.titleLarge, maxLines = 2)
                } else {
                    Text(trek.arrivalText(), Modifier.testTag("arrival"), style = Moss.type.headlineMedium)
                    Text(
                        "${durationText(trek.secondsLeft)} · ${distanceText(trek.metersLeft)}",
                        Modifier.testTag("left"),
                        color = Moss.colors.muted,
                        style = Moss.type.bodyMedium,
                    )
                }
            }
            val speaking = voice == Voice.READY || voice == Voice.STARTING
            if (!trek.progress.arrived) {
                IconAction(
                    if (speaking) Icons.voiceOn else Icons.voiceOff,
                    if (speaking) R.string.voice_off else R.string.voice_on,
                    Modifier.testTag("voice"),
                    if (speaking) Moss.colors.accent else Moss.colors.muted,
                ) { actions.onVoice(!speaking) }
            }
            Button(actions.onStop, Modifier.testTag("stop")) { Text(stringResource(if (trek.progress.arrived) R.string.done else R.string.stop)) }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VoiceHint(actions: DriveActions) {
    AlertDialog(
        onDismissRequest = actions.onVoiceClosed,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(R.string.voice_missing), Modifier.testTag("voice-missing")) },
        text = { Text(stringResource(R.string.voice_missing_hint)) },
        confirmButton = { Action(R.string.open_settings, onClick = actions.onVoiceSettings) },
        dismissButton = { Action(R.string.close, Modifier.testTag("voice-close"), onClick = actions.onVoiceClosed) },
    )
}
