package io.github.leonardroepcke.clock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.input.KeyboardType
import io.github.leonardroepcke.clock.R
import io.github.leonardroepcke.clock.core.Timer
import io.github.leonardroepcke.clock.core.countdownText
import io.github.leonardroepcke.clock.core.digitsToMillis
import io.github.leonardroepcke.clock.core.extend
import io.github.leonardroepcke.clock.core.pause
import io.github.leonardroepcke.clock.core.reset
import io.github.leonardroepcke.clock.core.start
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

private val quickMinutes = listOf(1, 3, 5, 10, 15, 30)

@Composable
fun TimersScreen(
    timers: List<Timer>,
    onAdd: (String, Long) -> Unit,
    onChange: (Long, (Timer) -> Timer) -> Unit,
    onRemove: (Long) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item(key = "new") { NewTimer(onAdd) }
        items(timers.asReversed(), key = { it.id }) { timer -> TimerCard(timer, { onChange(timer.id, it) }, { onRemove(timer.id) }) }
    }
}

@Composable
private fun NewTimer(onAdd: (String, Long) -> Unit) {
    var label by rememberSaveable { mutableStateOf("") }
    var digits by rememberSaveable { mutableStateOf("") }
    val add = { millis: Long ->
        onAdd(label.trim(), millis)
        label = ""
        digits = ""
    }
    Card {
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.name_optional)) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            quickMinutes.forEach { minutes ->
                OutlinedButton({ add(minutes * 60_000L) }, Modifier.testTag("quick-$minutes")) { Text(stringResource(R.string.minutes, minutes)) }
            }
        }
        OutlinedTextField(
            digits,
            { typed -> digits = typed.filter(Char::isDigit).take(6) },
            Modifier.fillMaxWidth().testTag("digits"),
            singleLine = true,
            label = { Text(stringResource(R.string.type_time)) },
            suffix = { Text(countdownText(digitsToMillis(digits))) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Button({ add(digitsToMillis(digits)) }, Modifier.fillMaxWidth().testTag("start-timer"), enabled = digitsToMillis(digits) > 0) {
            Text(stringResource(R.string.start))
        }
    }
}

@Composable
private fun TimerCard(timer: Timer, onChange: ((Timer) -> Timer) -> Unit, onRemove: () -> Unit) {
    val now = System::currentTimeMillis
    Card(Modifier.testTag("timer-${timer.id}")) {
        Text(timer.label.ifBlank { stringResource(R.string.timer) }, color = Moss.colors.muted, style = Moss.type.titleSmall)
        Countdown(timer)
        Row {
            if (timer.running) Action(R.string.pause) { onChange { it.pause(now()) } } else Action(R.string.start) { onChange { it.start(now()) } }
            Action(R.string.one_minute_more) { onChange { it.extend(60_000, now()) } }
            Action(R.string.reset) { onChange(Timer::reset) }
            Action(R.string.delete, onRemove)
        }
    }
}

@Composable
private fun Countdown(timer: Timer) {
    val now by rememberNow(timer.running, 100)
    Text(countdownText(timer.left(now)), color = Moss.colors.ink, style = Moss.type.displayMedium)
}
