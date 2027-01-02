package io.github.leonardroepcke.cpr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cpr.R
import io.github.leonardroepcke.cpr.core.Beat
import io.github.leonardroepcke.cpr.core.Mode
import io.github.leonardroepcke.cpr.core.SAMPLE_RATE
import io.github.leonardroepcke.cpr.core.Session
import io.github.leonardroepcke.cpr.core.Sound
import io.github.leonardroepcke.cpr.core.at
import io.github.leonardroepcke.cpr.core.compressionNumber
import io.github.leonardroepcke.cpr.core.cycleNumber
import io.github.leonardroepcke.cpr.core.durationText
import io.github.leonardroepcke.cpr.core.isNearBreath
import io.github.leonardroepcke.cpr.core.secondsLeft
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

private const val PULSE_FRAMES = SAMPLE_RATE * 3 / 10
private const val PULSE_STEPS = 8

private data class Look(val fill: Color, val ink: Color, val pulse: Color)

@Composable
fun RunningScreen(session: Session, heardFrame: () -> Long, onMode: (Mode) -> Unit, onStop: () -> Unit) {
    val heard = rememberHeard(heardFrame)
    val beat by remember(session.timeline) { derivedStateOf { session.timeline.at(heard.longValue) } }
    KeepScreenOn()
    Halves(main = { modifier ->
        Column(modifier, Arrangement.spacedBy(Space.md)) {
            Header(session, beat, heard)
            BeatPanel(session, beat, heard, Modifier.weight(1f).fillMaxWidth())
        }
    }) {
        ModeButtons(session.timeline.mode, onMode)
        VolumeButton(Modifier.fillMaxWidth())
        BigButton(stringResource(R.string.stop), Moss.colors.danger, onStop, Modifier.fillMaxWidth().height(120.dp).testTag("stop"))
    }
}

@Composable
private fun rememberHeard(heardFrame: () -> Long) = remember { mutableLongStateOf(heardFrame()) }.also { heard ->
    LaunchedEffect(Unit) { while (true) withFrameNanos { heard.longValue = heardFrame() } }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun Header(session: Session, beat: Beat, heard: State<Long>) {
    val seconds by remember(session.startedNanos) {
        derivedStateOf { heard.value.let { (System.nanoTime() - session.startedNanos) / 1_000_000_000 } }
    }
    val spoken = durationText(seconds / 60 * 60_000)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        val silent = Modifier.clearAndSetSemantics { contentDescription = spoken }
        Text(durationText(seconds * 1000), silent, color = Moss.colors.ink, style = Moss.type.displayLarge)
        val side = if (beat.mode.hasCycles) stringResource(R.string.cycle, session.timeline.cycleNumber(beat)) else stringResource(R.string.rate)
        val sideStyle = if (beat.mode.hasCycles) Moss.type.displaySmall else Moss.type.titleLarge
        Text(side, Modifier.testTag("cycle"), color = Moss.colors.ink, style = sideStyle)
    }
}

@Composable
private fun BeatPanel(session: Session, beat: Beat, heard: State<Long>, modifier: Modifier) {
    val look = lookOf(beat.cue.sound)
    val left by remember(beat) { derivedStateOf { secondsLeft(beat, heard.value) } }
    val pulse by remember(beat) { derivedStateOf { pulseLeft(heard.value - beat.frame) } }
    val pausing = beat.cue.compression == 0
    val number = if (pausing) left else session.timeline.compressionNumber(beat)
    BoxWithConstraints(
        modifier.clip(MaterialTheme.shapes.large).background(look.fill).drawBehind { drawRect(look.pulse, alpha = pulse / PULSE_STEPS.toFloat()) },
        contentAlignment = Alignment.Center,
    ) {
        val phase = phaseTitle(beat)
        val phaseStyle = fittingStyle(maxOf(phase.length, 12), maxWidth, maxHeight * 0.2f)
        val numberStyle = fittingStyle(number.toString().length, maxWidth, maxHeight * 0.72f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(phase, Modifier.testTag("phase"), color = look.ink, style = phaseStyle, maxLines = 1)
            Text(number.toString(), Modifier.clearAndSetSemantics { }, color = look.ink, style = numberStyle, maxLines = 1)
        }
    }
}

private fun pulseLeft(age: Long): Long = PULSE_STEPS - (age * PULSE_STEPS / PULSE_FRAMES).coerceIn(0, PULSE_STEPS.toLong())

@Composable
private fun phaseTitle(beat: Beat): String = when {
    beat.cue.breath > 0 && beat.mode.breaths > 1 -> stringResource(R.string.breathe_of, beat.cue.breath, beat.mode.breaths)
    beat.cue.breath > 0 -> stringResource(R.string.breathe_one)
    beat.mode.hasCycles -> stringResource(R.string.compressions)
    else -> stringResource(R.string.mode_metronome)
}

@Composable
private fun lookOf(sound: Sound): Look = when {
    sound == Sound.Breath -> Look(Moss.colors.info, Moss.colors.onAccent, Color.Transparent)
    sound.isNearBreath -> Look(Moss.colors.warning, Moss.colors.onAccent, Color.Transparent)
    sound == Sound.Accent -> Look(Moss.colors.accentSoft, Moss.colors.ink, Moss.colors.accent.copy(alpha = 0.7f))
    else -> Look(Moss.colors.surface, Moss.colors.ink, Moss.colors.accentSoft)
}
