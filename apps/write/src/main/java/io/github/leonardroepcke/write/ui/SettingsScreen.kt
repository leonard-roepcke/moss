package io.github.leonardroepcke.write.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.write.R
import io.github.leonardroepcke.write.data.WriteRepository

private val engineTitles = mapOf(
    "groq-large" to (R.string.engine_large to R.string.engine_large_text),
    "groq-small" to (R.string.engine_small to R.string.engine_small_text),
)

@Composable
fun SettingsScreen(repository: WriteRepository, onBack: () -> Unit, onSetUp: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val key by repository.key.collectAsStateWithLifecycle()
    Header(R.string.settings, onBack)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.md), Arrangement.spacedBy(Space.md)) {
        EngineCard(repository)
        Card {
            Text(stringResource(R.string.key), color = Moss.colors.ink, style = Moss.type.titleMedium)
            Hint(stringResource(if (key == null) R.string.no_key else R.string.key_saved))
            Row {
                Action(if (key == null) R.string.connect else R.string.change_key, "change-key", onSetUp)
                if (key != null) Action(R.string.remove_key, "remove-key", repository::removeKey)
            }
        }
        HistoryCard(repository)
        PrivacyCard()
    }
}

@Composable
private fun EngineCard(repository: WriteRepository) = Card {
    val settings by repository.settings.collectAsStateWithLifecycle()
    val quotas by repository.quotas.collectAsStateWithLifecycle()
    Text(stringResource(R.string.model), color = Moss.colors.ink, style = Moss.type.titleMedium)
    repository.engines.forEach { engine ->
        val (title, text) = engineTitles.getValue(engine.id)
        val choose = { repository.change { it.copy(engineId = engine.id) } }
        Row(Modifier.fillMaxWidth().clickable(onClick = choose).testTag(engine.id), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(settings.engineId == engine.id, choose)
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), color = Moss.colors.ink, style = Moss.type.bodyLarge)
                val quota = quotas[engine.id]?.at(System.currentTimeMillis())
                Hint(if (quota == null) stringResource(text) else stringResource(R.string.remaining, quota.remaining, quota.limit))
            }
        }
    }
}

@Composable
private fun HistoryCard(repository: WriteRepository) = Card {
    val settings by repository.settings.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.keep_history), color = Moss.colors.ink, style = Moss.type.titleMedium)
            Hint(stringResource(R.string.keep_history_text))
        }
        Switch(settings.keepHistory, { on -> repository.change { it.copy(keepHistory = on) } }, Modifier.testTag("keep-history"))
    }
}
