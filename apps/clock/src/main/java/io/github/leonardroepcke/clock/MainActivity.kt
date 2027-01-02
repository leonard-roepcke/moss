package io.github.leonardroepcke.clock

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.leonardroepcke.clock.core.Request
import io.github.leonardroepcke.clock.core.addAlarm
import io.github.leonardroepcke.clock.core.addStopwatch
import io.github.leonardroepcke.clock.core.addTimer
import io.github.leonardroepcke.clock.core.changeAlarm
import io.github.leonardroepcke.clock.core.changeStopwatch
import io.github.leonardroepcke.clock.core.changeTimer
import io.github.leonardroepcke.clock.core.remove
import io.github.leonardroepcke.clock.core.wholeMinutes
import io.github.leonardroepcke.clock.link.canStartFocus
import io.github.leonardroepcke.clock.link.readRequest
import io.github.leonardroepcke.clock.link.startFocus
import io.github.leonardroepcke.clock.ui.AlarmsScreen
import io.github.leonardroepcke.clock.ui.NewTimer
import io.github.leonardroepcke.clock.ui.StopwatchesScreen
import io.github.leonardroepcke.clock.ui.TimersScreen
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val tabs = listOf(R.string.timers, R.string.stopwatches, R.string.alarms)

class MainActivity : ComponentActivity() {
    private var tab by mutableIntStateOf(0)
    private var request by mutableStateOf<Request?>(null)
    private var offersFocus by mutableStateOf(false)
    private val askForNotices = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tab = savedInstanceState?.getInt("tab") ?: 0
        if (savedInstanceState?.getBoolean("unread") != false) follow(intent)
        setContent { MossTheme { ClockScreen() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { offersFocus = withContext(Dispatchers.IO) { canStartFocus(applicationContext) } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
        outState.putBoolean("unread", request != null)
    }

    private fun follow(intent: Intent) {
        val wanted = readRequest(intent) ?: return
        request = wanted
        tab = if (wanted is Request.NewAlarm || wanted == Request.Alarms) 2 else 0
    }

    private fun allowNotices() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        askForNotices.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun startTimer(timer: NewTimer) {
        clock.update { it.addTimer(timer.label, timer.lengthMillis, System.currentTimeMillis()) }
        allowNotices()
        if (!timer.focuses) return
        lifecycleScope.launch {
            val answer = withContext(Dispatchers.IO) { startFocus(applicationContext, wholeMinutes(timer.lengthMillis)) }
            Toast.makeText(applicationContext, answer, Toast.LENGTH_LONG).show()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
    @Composable
    private fun ClockScreen() {
        Box(Modifier.fillMaxSize().background(Moss.colors.background).semantics { testTagsAsResourceId = true }) {
            Column(Modifier.safeDrawingPadding()) {
                PrimaryTabRow(tab, containerColor = Moss.colors.background) {
                    tabs.forEachIndexed { i, title ->
                        Tab(i == tab, { tab = i }, Modifier.testTag("tab-$i"), text = { Text(stringResource(title)) })
                    }
                }
                TabContent()
            }
        }
    }

    @Composable
    private fun TabContent() {
        val repository = clock
        val state by repository.state.collectAsStateWithLifecycle()
        val remove = { id: Long -> repository.update { it.remove(id) } }
        when (tab) {
            0 -> TimersScreen(
                state.timers,
                request as? Request.NewTimer,
                { request = null },
                offersFocus,
                ::startTimer,
                { id, change -> repository.update { it.changeTimer(id, change) } },
                remove,
            )
            1 -> StopwatchesScreen(
                state.stopwatches,
                { label -> repository.update { it.addStopwatch(label, System.currentTimeMillis()) } },
                { id, change -> repository.update { it.changeStopwatch(id, change) } },
                remove,
            )
            else -> AlarmsScreen(
                state.alarms,
                (request as? Request.NewAlarm)?.alarm,
                { request = null },
                { alarm -> repository.update { it.addAlarm(alarm) }.also { allowNotices() } },
                { id, change -> repository.update { it.changeAlarm(id, change) } },
                remove,
            )
        }
    }
}
