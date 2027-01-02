package io.github.leonardroepcke.clock.ring

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.clock.R
import io.github.leonardroepcke.clock.clock
import io.github.leonardroepcke.clock.core.ringingLabels
import io.github.leonardroepcke.clock.ui.rememberNow
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossTheme
import io.github.leonardroepcke.moss.ui.Space

class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by clock.state.collectAsStateWithLifecycle()
            val now by rememberNow(true, 500)
            val labels = state.ringingLabels(now)
            LaunchedEffect(labels.isEmpty()) { if (labels.isEmpty()) finish() }
            MossTheme { RingScreen(labels, { send(RingService.STOP) }, { send(RingService.SNOOZE) }) }
        }
    }

    private fun send(action: String) {
        startService(Intent(this, RingService::class.java).setAction(action))
    }
}

@Composable
private fun RingScreen(labels: List<String>, onStop: () -> Unit, onSnooze: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Moss.colors.background).safeDrawingPadding().padding(Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.lg, Alignment.Bottom),
    ) {
        labels.forEach { Text(it, color = Moss.colors.ink, style = Moss.type.displayMedium) }
        Button(onStop, Modifier.fillMaxWidth().padding(top = Space.xxl).heightIn(min = 72.dp)) { Text(stringResource(R.string.stop)) }
        OutlinedButton(onSnooze, Modifier.fillMaxWidth().heightIn(min = 72.dp)) { Text(stringResource(R.string.snooze)) }
    }
}
