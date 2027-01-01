package io.github.leonardroepcke.cards

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.leonardroepcke.cards.core.Draft
import io.github.leonardroepcke.cards.core.draftFrom
import io.github.leonardroepcke.cards.remind.ReminderSetting
import io.github.leonardroepcke.cards.sync.SyncJob
import io.github.leonardroepcke.cards.ui.CardsUi
import io.github.leonardroepcke.cards.ui.Incoming
import io.github.leonardroepcke.moss.ui.MossTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Incoming?>(null)
    private var refused by mutableStateOf(false)
    private var wanted: ReminderSetting? = null
    private val askForNotices = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        wanted?.takeIf { granted }?.let(cards.reminder::change)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incoming = savedInstanceState?.getStringArray("draft")?.let { Incoming(savedInstanceState.getInt("number"), Draft(it[0], it[1])) }
        if (savedInstanceState == null) receive(intent)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { cards.repository.keepTrying() } }
        setContent { MossTheme { CardsUi(cards, incoming, refused, ::changeReminder) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val latest = incoming ?: return
        outState.putInt("number", latest.number)
        outState.putStringArray("draft", arrayOf(latest.draft.front, latest.draft.back))
    }

    override fun onStart() {
        super.onStart()
        cards.reminder.clear()
        cards.repository.refreshDay()
        cards.repository.syncSoon()
    }

    override fun onStop() {
        super.onStop()
        val waiting = cards.repository.state.value?.work?.events.orEmpty().isNotEmpty()
        if (!waiting || cards.repository.link.value.repository == null) return
        cards.repository.syncSoon()
        SyncJob.plan(this)
    }

    private fun receive(intent: Intent) {
        val draft = draftIn(intent) ?: return
        incoming = Incoming((incoming?.number ?: 0) + 1, draft)
    }

    private fun draftIn(intent: Intent): Draft? {
        val link = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW }
        val text = intent.getCharSequenceExtra(if (intent.action == Intent.ACTION_SEND) Intent.EXTRA_TEXT else Intent.EXTRA_PROCESS_TEXT)
        return when {
            link != null && link.path == "/new" -> Draft(link.getQueryParameter("front").orEmpty(), link.getQueryParameter("back").orEmpty())
            text != null -> draftFrom(intent.getStringExtra(Intent.EXTRA_SUBJECT), text.toString())
            else -> null
        }
    }

    private fun changeReminder(setting: ReminderSetting) {
        if (!setting.enabled || cards.reminder.allowed() || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            refused = false
            cards.reminder.change(setting)
            return
        }
        wanted = setting
        askForNotices.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
