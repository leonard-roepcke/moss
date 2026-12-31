package io.github.leonardroepcke.clock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.leonardroepcke.clock.R
import io.github.leonardroepcke.clock.core.Stopwatch
import io.github.leonardroepcke.clock.core.lap
import io.github.leonardroepcke.clock.core.lapLengths
import io.github.leonardroepcke.clock.core.pause
import io.github.leonardroepcke.clock.core.reset
import io.github.leonardroepcke.clock.core.start
import io.github.leonardroepcke.clock.core.stopwatchText
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

@Composable
fun StopwatchesScreen(
    watches: List<Stopwatch>,
    onAdd: (String) -> Unit,
    onChange: (Long, (Stopwatch) -> Stopwatch) -> Unit,
    onRemove: (Long) -> Unit,
) {
    var label by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item(key = "new") {
            Card {
                OutlinedTextField(
                    label,
                    { label = it },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.name_optional)) },
                )
                Button({ onAdd(label.trim()).also { label = "" } }, Modifier.fillMaxWidth().testTag("start-stopwatch")) {
                    Text(stringResource(R.string.new_stopwatch))
                }
            }
        }
        items(watches.asReversed(), key = { it.id }) { watch -> StopwatchCard(watch, { onChange(watch.id, it) }, { onRemove(watch.id) }) }
    }
}

@Composable
private fun StopwatchCard(watch: Stopwatch, onChange: ((Stopwatch) -> Stopwatch) -> Unit, onRemove: () -> Unit) {
    val now = System::currentTimeMillis
    Card(Modifier.testTag("stopwatch-${watch.id}")) {
        Text(watch.label.ifBlank { stringResource(R.string.stopwatch) }, color = Moss.colors.muted, style = Moss.type.titleSmall)
        Elapsed(watch)
        Row {
            if (watch.running) Action(R.string.pause) { onChange { it.pause(now()) } } else Action(R.string.start) { onChange { it.start(now()) } }
            if (watch.running) Action(R.string.lap) { onChange { it.lap(now()) } } else Action(R.string.reset) { onChange(Stopwatch::reset) }
            Action(R.string.delete, onRemove)
        }
        watch.lapLengths().withIndex().reversed().forEach { (i, length) ->
            Text("${i + 1}   ${stopwatchText(length)}", color = Moss.colors.muted, style = Moss.type.bodyMedium)
        }
    }
}

@Composable
private fun Elapsed(watch: Stopwatch) {
    val now by rememberNow(watch.running, 0)
    Text(stopwatchText(watch.elapsed(now).coerceAtLeast(0)), color = Moss.colors.ink, style = Moss.type.displayMedium)
}
