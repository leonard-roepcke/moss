package io.github.leonardroepcke.cards.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.cards.CardsApp
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.AddEvent
import io.github.leonardroepcke.cards.core.Card
import io.github.leonardroepcke.cards.core.Draft
import io.github.leonardroepcke.cards.core.ReviewEvent
import io.github.leonardroepcke.cards.core.Run
import io.github.leonardroepcke.cards.core.Stage
import io.github.leonardroepcke.cards.data.CardsState
import io.github.leonardroepcke.cards.data.Link
import io.github.leonardroepcke.cards.remind.ReminderSetting
import io.github.leonardroepcke.moss.ui.Moss
import java.time.LocalDate
import java.util.UUID

const val HOME = "home"
const val SESSION = "session"
const val NEW = "new"
private const val SHARED = "shared"
const val STATISTICS = "statistics"
const val SETTINGS = "settings"
const val CARDS = "cards/"
const val CARD = "card/"
const val EDIT = "edit/"

private val runSaver: Saver<Run, Any> = listSaver(
    { listOf(ArrayList(it.keys), it.index, it.stage.name, HashMap(it.grades), it.practice) },
    { saved ->
        @Suppress("UNCHECKED_CAST")
        Run(saved[0] as List<String>, saved[1] as Int, Stage.valueOf(saved[2] as String), saved[3] as Map<String, Int>, saved[4] as Boolean)
    },
)

data class Incoming(val number: Int, val draft: Draft)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CardsUi(app: CardsApp, incoming: Incoming?, refused: Boolean, onReminder: (ReminderSetting) -> Unit) {
    val state by app.repository.state.collectAsStateWithLifecycle()
    var stack by rememberSaveable { mutableStateOf(ArrayList(listOf(HOME))) }
    var used by rememberSaveable { mutableStateOf(0) }
    val open = { screen: String -> stack = ArrayList(stack + screen) }
    val back = { stack = ArrayList(stack.dropLast(1).ifEmpty { listOf(HOME) }) }
    LaunchedEffect(incoming) {
        if (incoming != null && incoming.number > used) {
            used = incoming.number
            stack = ArrayList(stack.filter { it != SHARED } + SHARED)
        }
    }
    BackHandler(stack.size > 1) { back() }
    Box(Modifier.fillMaxSize().background(Moss.colors.background).semantics { testTagsAsResourceId = true }) {
        Box(Modifier.safeDrawingPadding()) {
            val screen = stack.last()
            val loaded = state
            if (loaded == null || screen == HOME) {
                val link by app.repository.link.collectAsStateWithLifecycle()
                HomeRoute(app, loaded, link, open)
            } else {
                Screens(app, loaded, screen, incoming, refused, onReminder, open, back)
            }
        }
    }
}

@Composable
private fun HomeRoute(app: CardsApp, state: CardsState?, link: Link, open: (String) -> Unit) {
    HomeScreen(state, link, open) { cards ->
        app.lesson = cards.map(Card::key)
        open("$SESSION${System.currentTimeMillis()}")
    }
}

@Composable
private fun Screens(
    app: CardsApp,
    state: CardsState,
    screen: String,
    incoming: Incoming?,
    refused: Boolean,
    onReminder: (ReminderSetting) -> Unit,
    open: (String) -> Unit,
    back: () -> Unit,
) {
    val link by app.repository.link.collectAsStateWithLifecycle()
    key(screen) {
        when {
            screen.startsWith(SESSION) -> SessionRoute(app, state, back)
            screen == NEW -> NewRoute(app, state, Draft(), null, back)
            screen == SHARED -> key(incoming?.number) { NewRoute(app, state, incoming?.draft ?: Draft(), null, back) }
            screen == STATISTICS -> StatisticsScreen(state, open, back)
            screen == SETTINGS -> {
                val reminder by app.reminder.setting.collectAsStateWithLifecycle()
                val actions = SettingsActions(app.repository::connect, app.repository::disconnect, app.repository::syncSoon, onReminder, back)
                SettingsScreen(link, state.work.events.size, reminder, refused, actions)
            }
            screen.startsWith(CARDS) -> CardsScreen(state, screen.removePrefix(CARDS), open, back)
            screen.startsWith(EDIT) -> state.pending[screen.removePrefix(EDIT)]?.let { card ->
                NewRoute(app, state, Draft(card.front, card.back), card, back)
            } ?: Gone(back)
            else -> state.byKey[screen.removePrefix(CARD)]?.let { card ->
                val pending = state.pending[card.key]?.takeIf { !link.syncing && state.work.attempt == null }
                val delete = {
                    pending?.let(app.repository::removeCard)
                    back()
                }
                CardScreen(state, card, pending != null, { open("$EDIT${card.key}") }, delete, back)
            } ?: Gone(back)
        }
    }
}

@Composable
private fun Gone(back: () -> Unit) = LaunchedEffect(Unit) { back() }

@Composable
private fun NewRoute(app: CardsApp, state: CardsState, draft: Draft, edited: AddEvent?, back: () -> Unit) {
    val context = LocalContext.current
    val save = { card: AddEvent ->
        if (edited == null) app.repository.add(card) else app.repository.replaceCard(edited, card)
        Toast.makeText(context, context.getString(R.string.saved, card.key.substringBeforeLast('/')), Toast.LENGTH_SHORT).show()
        app.repository.syncSoon()
        back()
    }
    NewCardScreen(state, draft, edited, save, back)
}

@Composable
private fun SessionRoute(app: CardsApp, state: CardsState, back: () -> Unit) {
    var run by rememberSaveable(stateSaver = runSaver) { mutableStateOf(Run(app.lesson)) }
    val steps = remember { Steps() }
    val isDone = { key: String -> key !in state.byKey || !run.practice && state.entries[key]?.reviewOn(LocalDate.now().toString()) != null }
    val actions = SessionActions(
        onRun = { run = it },
        onGrade = { step, grade, note ->
            if (!run.practice) app.repository.add(reviewOf(state, run, step, grade, note))
            run = run.graded(grade, isDone)
            if (run.finished) app.repository.syncSoon()
        },
        onClose = back,
        onPractise = {
            steps.clear()
            run = Run(it, practice = true)
        },
    )
    SessionScreen(state, run, steps, actions)
}

private fun reviewOf(state: CardsState, run: Run, step: Step, grade: Int, note: String): ReviewEvent {
    val date = LocalDate.now().toString()
    val seen = if (step.key in run.grades) state.entries[step.key]?.reviewOn(date) else step.seen
    return ReviewEvent(
        id = UUID.randomUUID().toString(),
        key = step.key,
        date = date,
        grade = grade,
        task = "phone, self-graded: ${step.prompt.task.take(120)}",
        notes = listOf(note).filter(String::isNotEmpty),
        seen = seen?.takeIf { it.date == date },
    )
}
