package io.github.leonardroepcke.write.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.write.R
import io.github.leonardroepcke.write.core.Problem
import io.github.leonardroepcke.write.data.WriteRepository
import io.github.leonardroepcke.write.engine.EngineException
import kotlinx.coroutines.launch

private const val KEYS_PAGE = "https://console.groq.com/keys"
const val DATA_PAGE = "https://console.groq.com/settings/data-controls"

@Composable
fun SetupScreen(repository: WriteRepository, onBack: () -> Unit, onDone: () -> Unit) = Column(Modifier.fillMaxSize()) {
    Header(R.string.connect_title, onBack)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.md), Arrangement.spacedBy(Space.md)) {
        PrivacyCard()
        KeyCard(repository, onDone)
    }
}

@Composable
fun PrivacyCard() = Card {
    val context = LocalContext.current
    Text(stringResource(R.string.privacy_title), color = Moss.colors.ink, style = Moss.type.titleMedium)
    Text(stringResource(R.string.privacy_text), color = Moss.colors.ink, style = Moss.type.bodyMedium)
    Action(R.string.data_settings, "data-settings") { context.openPage(DATA_PAGE) }
}

@Composable
private fun KeyCard(repository: WriteRepository, onDone: () -> Unit) = Card {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<Problem?>(null) }
    var busy by remember { mutableStateOf(false) }
    Text(stringResource(R.string.steps_title), color = Moss.colors.ink, style = Moss.type.titleMedium)
    Text(stringResource(R.string.steps_text), color = Moss.colors.ink, style = Moss.type.bodyMedium)
    Action(R.string.open_groq, "open-groq") { context.openPage(KEYS_PAGE) }
    OutlinedTextField(
        key,
        {
            key = it.filterNot(Char::isWhitespace)
            problem = null
        },
        Modifier.fillMaxWidth().testTag("key"),
        singleLine = true,
        label = { Text(stringResource(R.string.key)) },
        isError = problem != null,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    problem?.let { Text(problemText(it), Modifier.testTag("problem"), color = Moss.colors.danger, style = Moss.type.bodySmall) }
    Button(
        {
            busy = true
            scope.launch {
                try {
                    repository.saveKey(key)
                    onDone()
                } catch (error: EngineException) {
                    problem = error.problem
                } finally {
                    busy = false
                }
            }
        },
        Modifier.testTag("save-key"),
        enabled = !busy && key.isNotEmpty() && key.all { it.code in 33..126 },
    ) { Text(stringResource(if (busy) R.string.checking_key else R.string.agree_and_connect)) }
}
