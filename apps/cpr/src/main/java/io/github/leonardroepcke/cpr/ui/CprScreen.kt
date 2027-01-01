package io.github.leonardroepcke.cpr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.cpr.R
import io.github.leonardroepcke.cpr.beat.Metronome
import io.github.leonardroepcke.cpr.core.Mode
import io.github.leonardroepcke.cpr.core.SessionRecord
import io.github.leonardroepcke.cpr.data.SessionStore
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CprScreen(metronome: Metronome, store: SessionStore, onStart: (Mode) -> Unit, onStop: () -> Unit) {
    val session by metronome.session.collectAsStateWithLifecycle()
    val last by metronome.last.collectAsStateWithLifecycle()
    val records by store.records.collectAsStateWithLifecycle()
    var showRecords by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { showRecords = false }
    var mode by rememberSaveable { mutableStateOf(store.mode) }
    val choose = { chosen: Mode ->
        mode = chosen
        store.mode = chosen
        metronome.change(chosen)
    }
    Box(Modifier.fillMaxSize().background(Moss.colors.background).semantics { testTagsAsResourceId = true }.safeDrawingPadding()) {
        val running = session
        when {
            running != null -> RunningScreen(running, metronome::heardFrame, choose, onStop)
            showRecords -> {
                BackHandler { showRecords = false }
                SessionsScreen(records, { showRecords = false }, store::remove)
            }
            else -> ReadyScreen(mode, last, choose, { onStart(mode) }) { showRecords = true }
        }
    }
}

@Composable
private fun ReadyScreen(mode: Mode, last: SessionRecord?, onMode: (Mode) -> Unit, onStart: () -> Unit, onSessions: () -> Unit) = Halves(
    main = { modifier -> BigButton(stringResource(R.string.start), Moss.colors.accent, onStart, modifier.testTag("start")) },
) {
    if (last != null) RecordSummary(last)
    ModeButtons(mode, onMode)
    Text(
        stringResource(mode.hint),
        Modifier.fillMaxWidth(),
        color = Moss.colors.muted,
        style = Moss.type.bodyLarge,
        textAlign = TextAlign.Center,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        VolumeButton(Modifier.weight(1.6f))
        QuietButton(stringResource(R.string.sessions), onSessions, Modifier.weight(1f).testTag("sessions"))
    }
    Text(
        stringResource(R.string.aid),
        Modifier.fillMaxWidth(),
        color = Moss.colors.muted,
        style = Moss.type.bodySmall,
        textAlign = TextAlign.Center,
    )
}

@Composable
fun Halves(main: @Composable (Modifier) -> Unit, side: @Composable ColumnScope.() -> Unit) = BoxWithConstraints(
    Modifier.fillMaxSize().padding(Space.lg),
) {
    if (maxWidth > maxHeight) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
            main(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(Space.md, Alignment.Bottom), content = side)
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
            main(Modifier.weight(1f).fillMaxWidth())
            side()
        }
    }
}
