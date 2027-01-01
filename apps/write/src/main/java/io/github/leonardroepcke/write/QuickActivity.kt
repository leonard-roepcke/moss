package io.github.leonardroepcke.write

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossTheme
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.ui.QuickSheet

class QuickActivity : ComponentActivity() {
    private val model: WriteModel by viewModels()

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        if (text.isNullOrBlank()) return finish()
        val editable = !intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        val mode = if (intent.component?.className.orEmpty().endsWith("Translate")) Mode.TRANSLATE else Mode.IMPROVE
        if (savedInstanceState == null) model.fill(text, mode, runNow = true)
        setContent {
            MossTheme {
                val state by model.state.collectAsStateWithLifecycle()
                val key by repository.key.collectAsStateWithLifecycle()
                val taps = remember { MutableInteractionSource() }
                Box(
                    Modifier.fillMaxSize().background(Moss.colors.backdrop).clickable(taps, null, onClick = ::finish)
                        .semantics { testTagsAsResourceId = true }.safeDrawingPadding().padding(Space.md),
                    Alignment.BottomCenter,
                ) {
                    QuickSheet(model, state, key != null || !repository.keyLoaded.isCompleted, editable, ::replace, ::openInWrite)
                }
            }
        }
    }

    private fun replace(text: String) {
        setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, text))
        finish()
    }

    private fun openInWrite() {
        val text = model.state.value.request.text
        val open = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text)
        startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
