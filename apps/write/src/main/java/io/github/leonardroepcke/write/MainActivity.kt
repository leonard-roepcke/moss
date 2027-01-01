package io.github.leonardroepcke.write

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossTheme
import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.data.WriteRepository
import io.github.leonardroepcke.write.ui.EditorScreen
import io.github.leonardroepcke.write.ui.HistoryScreen
import io.github.leonardroepcke.write.ui.SettingsScreen
import io.github.leonardroepcke.write.ui.SetupScreen

enum class Screen { EDITOR, HISTORY, SETTINGS, SETUP }

class MainActivity : ComponentActivity() {
    private val model: WriteModel by viewModels()
    private var screen by mutableStateOf(Screen.EDITOR)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent { MossTheme { WriteScreens(model, repository, screen) { screen = it } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (fromRecents) return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let(::openLink)
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { fill(it.toString(), Mode.IMPROVE, runNow = true) }
        }
    }

    private fun openLink(link: Uri) {
        if (link.scheme != "moss" || link.host != "write" || link.isOpaque) return
        val mode = if (link.lastPathSegment == "translate") Mode.TRANSLATE else Mode.IMPROVE
        fill(link.getQueryParameter("text") ?: model.state.value.request.text, mode, runNow = false)
    }

    private fun fill(text: String, mode: Mode, runNow: Boolean) {
        screen = Screen.EDITOR
        model.fill(text, mode, runNow)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WriteScreens(model: WriteModel, repository: WriteRepository, screen: Screen, onScreen: (Screen) -> Unit) {
    var beforeSetup by rememberSaveable { mutableStateOf(Screen.EDITOR) }
    val back = { onScreen(if (screen == Screen.SETUP) beforeSetup else Screen.EDITOR) }
    val setUp = {
        beforeSetup = screen
        onScreen(Screen.SETUP)
    }
    BackHandler(screen != Screen.EDITOR, back)
    Box(Modifier.fillMaxSize().background(Moss.colors.background).semantics { testTagsAsResourceId = true }) {
        Box(Modifier.safeDrawingPadding()) {
            when (screen) {
                Screen.EDITOR -> EditorScreen(model, repository, setUp, onScreen)
                Screen.HISTORY -> HistoryScreen(repository, back) {
                    model.open(it)
                    onScreen(Screen.EDITOR)
                }
                Screen.SETTINGS -> SettingsScreen(repository, back, setUp)
                Screen.SETUP -> SetupScreen(repository, back) { onScreen(Screen.EDITOR) }
            }
        }
    }
}
