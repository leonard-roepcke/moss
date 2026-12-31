package io.github.leonardroepcke.clock

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.clock.core.addAlarm
import io.github.leonardroepcke.clock.core.addStopwatch
import io.github.leonardroepcke.clock.core.addTimer
import io.github.leonardroepcke.clock.core.changeAlarm
import io.github.leonardroepcke.clock.core.changeStopwatch
import io.github.leonardroepcke.clock.core.changeTimer
import io.github.leonardroepcke.clock.core.remove
import io.github.leonardroepcke.clock.data.ClockRepository
import io.github.leonardroepcke.clock.ui.AlarmsScreen
import io.github.leonardroepcke.clock.ui.StopwatchesScreen
import io.github.leonardroepcke.clock.ui.TimersScreen
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossTheme

private val tabs = listOf(R.string.timers, R.string.stopwatches, R.string.alarms)

class MainActivity : ComponentActivity() {
    private var tab by mutableIntStateOf(0)
    private val askForNotices = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tab = savedInstanceState?.getInt("tab") ?: tabFor(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askForNotices.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { MossTheme { ClockScreen(clock, tab) { tab = it } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Intent.ACTION_MAIN) tab = tabFor(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
    }

    private fun tabFor(intent: Intent): Int = if (intent.action == AlarmClock.ACTION_SHOW_ALARMS) 2 else 0
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun ClockScreen(repository: ClockRepository, tab: Int, onTab: (Int) -> Unit) {
    val state by repository.state.collectAsStateWithLifecycle()
    val now = System::currentTimeMillis
    val remove = { id: Long -> repository.update { it.remove(id) } }
    Box(Modifier.fillMaxSize().background(Moss.colors.background).semantics { testTagsAsResourceId = true }) {
        Column(Modifier.safeDrawingPadding()) {
            PrimaryTabRow(tab, containerColor = Moss.colors.background) {
                tabs.forEachIndexed { i, title -> Tab(i == tab, { onTab(i) }, Modifier.testTag("tab-$i"), text = { Text(stringResource(title)) }) }
            }
            when (tab) {
                0 -> TimersScreen(
                    state.timers,
                    { label, millis -> repository.update { it.addTimer(label, millis, now()) } },
                    { id, change -> repository.update { it.changeTimer(id, change) } },
                    remove,
                )
                1 -> StopwatchesScreen(
                    state.stopwatches,
                    { label -> repository.update { it.addStopwatch(label, now()) } },
                    { id, change -> repository.update { it.changeStopwatch(id, change) } },
                    remove,
                )
                else -> AlarmsScreen(
                    state.alarms,
                    { alarm -> repository.update { it.addAlarm(alarm) } },
                    { id, change -> repository.update { it.changeAlarm(id, change) } },
                    remove,
                )
            }
        }
    }
}
