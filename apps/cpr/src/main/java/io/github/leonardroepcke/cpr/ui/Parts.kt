package io.github.leonardroepcke.cpr.ui

import android.media.AudioManager
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.leonardroepcke.cpr.R
import io.github.leonardroepcke.cpr.core.Mode
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.delay

private val gloveHeight = 64.dp

val Mode.hint: Int
    get() = when (this) {
        Mode.Metronome -> R.string.hint_metronome
        Mode.ThirtyTwo -> R.string.hint_30_2
        Mode.FifteenTwo -> R.string.hint_15_2
        Mode.TenOne -> R.string.hint_10_1
    }

@Composable
fun modeTitle(mode: Mode): String = if (mode == Mode.Metronome) stringResource(R.string.mode_metronome) else mode.key

@Composable
fun fittingStyle(letters: Int, width: Dp, height: Dp): TextStyle {
    val size = min(width / (letters.coerceAtLeast(2) * 0.62f), height * 0.8f)
    val fixed = with(LocalDensity.current) { size.toSp() }
    return Moss.type.displayLarge.copy(fontSize = fixed, lineHeight = fixed)
}

@Composable
fun BigButton(title: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) = BoxWithConstraints(
    modifier.clip(MaterialTheme.shapes.large).background(color).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) {
    Text(title, color = Moss.colors.onAccent, style = fittingStyle(title.length + 1, maxWidth, maxHeight * 0.8f), maxLines = 1)
}

@Composable
fun QuietButton(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    val shape = MaterialTheme.shapes.medium
    val fill = if (selected) Moss.colors.accent else Moss.colors.surface
    val edge = if (selected) Moss.colors.accent else Moss.colors.lineStrong
    Box(
        modifier.heightIn(min = gloveHeight).clip(shape).background(fill).border(1.dp, edge, shape)
            .clickable(role = Role.Button, onClick = onClick).semantics { this.selected = selected }.padding(horizontal = Space.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, color = if (selected) Moss.colors.onAccent else Moss.colors.ink, style = Moss.type.titleMedium, maxLines = 1)
    }
}

@Composable
fun ModeButtons(selected: Mode, onMode: (Mode) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.sm)) {
    Mode.entries.forEach { mode ->
        val share = if (mode == Mode.Metronome) 1.7f else 1f
        QuietButton(modeTitle(mode), { onMode(mode) }, Modifier.weight(share).testTag("mode-${mode.key}"), mode == selected)
    }
}

@Composable
fun VolumeButton(modifier: Modifier = Modifier) {
    val audio = LocalContext.current.getSystemService(AudioManager::class.java)
    val largest = remember { audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) }
    var volume by remember { mutableStateOf(audio.getStreamVolume(AudioManager.STREAM_ALARM)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        }
    }
    val title = if (volume >= largest) R.string.volume_is_max else R.string.volume_raise
    val onClick = {
        raise(audio, largest)
        volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    }
    QuietButton(stringResource(title), onClick, modifier.testTag("volume"))
}

private fun raise(audio: AudioManager, largest: Int) {
    try {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, largest, AudioManager.FLAG_SHOW_UI)
    } catch (error: SecurityException) {
        Log.w("Cpr", "The volume may not be changed now", error)
    }
}
