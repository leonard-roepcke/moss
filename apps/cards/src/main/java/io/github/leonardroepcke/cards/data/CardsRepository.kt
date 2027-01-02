package io.github.leonardroepcke.cards.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.AddEvent
import io.github.leonardroepcke.cards.core.Card
import io.github.leonardroepcke.cards.core.Day
import io.github.leonardroepcke.cards.core.Entry
import io.github.leonardroepcke.cards.core.Event
import io.github.leonardroepcke.cards.core.Library
import io.github.leonardroepcke.cards.core.ReviewEvent
import io.github.leonardroepcke.cards.core.Stats
import io.github.leonardroepcke.cards.core.merge
import io.github.leonardroepcke.cards.core.moved
import io.github.leonardroepcke.cards.core.parseCards
import io.github.leonardroepcke.cards.core.planDay
import io.github.leonardroepcke.cards.core.statsOf
import io.github.leonardroepcke.cards.sync.Attempt
import io.github.leonardroepcke.cards.sync.GitHub
import io.github.leonardroepcke.cards.sync.Outcome
import io.github.leonardroepcke.cards.sync.Problem
import io.github.leonardroepcke.cards.sync.RemoteCopy
import io.github.leonardroepcke.cards.sync.SyncException
import io.github.leonardroepcke.cards.sync.Web
import io.github.leonardroepcke.cards.sync.synchronise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.Executors

data class CardsState(
    val copy: RemoteCopy,
    val work: Work,
    val library: Library,
    val cards: List<Card>,
    val byKey: Map<String, Card>,
    val today: LocalDate,
    val day: Day,
    val stats: Stats,
) {
    val entries: Map<String, Entry> get() = library.progress.cards

    val reviewedToday: Boolean get() = entries.values.any { it.reviewOn(today.toString()) != null }

    val pending: Map<String, AddEvent> by lazy { work.events.filterIsInstance<AddEvent>().associateBy(AddEvent::key) }
}

private const val FIRST_PAUSE_MILLIS = 10_000L
private const val LONGEST_PAUSE_MILLIS = 300_000L

data class Link(val repository: String? = null, val syncing: Boolean = false, val offline: Boolean = false, val problem: Problem? = null)

class CardsRepository(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val copyFile = AtomicFile(File(context.filesDir, "copy.json"))
    private val workFile = AtomicFile(File(context.filesDir, "work.json"))
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val vault = Vault(context)
    private val single = Mutex()
    private val current = MutableStateFlow<CardsState?>(null)
    private val connection = MutableStateFlow(Link())

    val state: StateFlow<CardsState?> = current.asStateFlow()
    val link: StateFlow<Link> = connection.asStateFlow()

    init {
        scope.launch {
            current.value = derived(load(copyFile, RemoteCopy(), ::parseCopy), load(workFile, Work(), ::parseWork))
            connection.value = Link(prefs.getString("repository", null)?.takeIf { vault.read() != null })
        }
    }

    suspend fun ready(): CardsState = state.filterNotNull().first()

    fun add(event: Event) = change { it.copy(events = it.events + event) }

    fun replaceCard(old: AddEvent, new: AddEvent) = change { work -> work.copy(events = work.events.map { if (it.id == old.id) new else it }) }

    fun removeCard(card: AddEvent) = change { work ->
        work.copy(events = work.events.filterNot { it.id == card.id || it is ReviewEvent && it.key == card.key })
    }

    suspend fun today(): CardsState = withContext(worker) {
        val state = ready()
        if (state.today != LocalDate.now()) publish(state.copy, state.work)
        ready()
    }

    fun refreshDay() {
        scope.launch { today() }
    }

    fun connect(repository: String, token: String) {
        scope.launch {
            vault.save(token)
            prefs.edit().putString("repository", repository).apply()
            connection.value = Link(repository)
            sync()
        }
    }

    fun disconnect() {
        scope.launch {
            vault.clear()
            prefs.edit().remove("repository").apply()
            connection.value = Link()
        }
    }

    suspend fun keepTrying() {
        var pause = FIRST_PAUSE_MILLIS
        while (true) {
            link.first { it.offline }
            delay(pause)
            if (link.value.offline) sync()
            pause = if (link.value.offline) minOf(pause * 2, LONGEST_PAUSE_MILLIS) else FIRST_PAUSE_MILLIS
        }
    }

    fun syncSoon() {
        scope.launch { sync() }
    }

    suspend fun sync(): Boolean = single.withLock {
        val start = ready()
        val (repository, token) = withContext(worker) { prefs.getString("repository", null) to vault.read() }
        if (repository == null || token == null) return true
        connection.value = connection.value.copy(syncing = true)
        val client = GitHub(Web(context.getString(R.string.github_api), token), repository)
        try {
            val outcome = withContext(Dispatchers.IO) {
                synchronise(client, start.copy, start.work.events, start.work.attempt, LocalDate.now(), ::remember)
            }
            withContext(worker) { finish(outcome) }
            settled(null)
        } catch (stopped: CancellationException) {
            connection.value = connection.value.copy(syncing = false)
            throw stopped
        } catch (error: Exception) {
            settled(error)
        }
    }

    private fun settled(error: Exception?): Boolean {
        if (error != null && error !is IOException && error !is SyncException) Log.e("Cards", "Sync failed", error)
        val problem = (error as? SyncException)?.problem ?: Problem.BROKEN.takeIf { error != null && error !is IOException }
        connection.value = connection.value.copy(syncing = false, offline = error is IOException, problem = problem)
        return error !is IOException && problem != Problem.BUSY
    }

    private fun remember(attempt: Attempt) = runBlocking(worker) {
        val state = ready()
        publish(state.copy, state.work.copy(attempt = attempt))
    }

    private fun finish(outcome: Outcome) {
        val state = current.value ?: return
        val left = state.work.events.filter { it.id !in outcome.sent }.map { it.moved(outcome.moved) }
        if (outcome.copy != state.copy) save(copyFile, printCopy(outcome.copy))
        publish(outcome.copy, state.work.copy(events = left, attempt = null))
    }

    private fun change(edit: (Work) -> Work) {
        scope.launch {
            val state = ready()
            publish(state.copy, edit(state.work))
        }
    }

    private fun publish(copy: RemoteCopy, work: Work) {
        val next = derived(copy, work)
        val before = current.value?.work
        current.value = next
        if (next.work != before) save(workFile, printWork(next.work))
    }

    private fun derived(copy: RemoteCopy, work: Work): CardsState {
        val today = LocalDate.now()
        val library = merge(copy.library, work.events).library
        val cards = parseCards(library.files)
        val day = planDay(cards, library.progress.cards, library.config, today, work.held)
        val stats = statsOf(cards, library.progress.cards, library.config, today)
        return CardsState(copy, work.copy(held = day.held), library, cards, cards.associateBy(Card::key), today, day, stats)
    }

    private fun <T> load(file: AtomicFile, empty: T, parse: (String) -> T): T = try {
        parse(file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        empty
    } catch (error: RuntimeException) {
        Log.e("Cards", "Saved state is unreadable, starting empty", error)
        file.baseFile.copyTo(File(context.filesDir, "${file.baseFile.name}.broken"), overwrite = true)
        empty
    }

    private fun save(file: AtomicFile, text: String) {
        val stream = file.startWrite()
        stream.write(text.encodeToByteArray())
        file.finishWrite(stream)
    }
}
