package io.github.leonardroepcke.files.work

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import io.github.leonardroepcke.files.core.Step
import io.github.leonardroepcke.files.core.child
import io.github.leonardroepcke.files.core.parentOf
import io.github.leonardroepcke.files.data.Library
import io.github.leonardroepcke.files.disk.Failure
import io.github.leonardroepcke.files.disk.Incoming
import io.github.leonardroepcke.files.disk.Meter
import io.github.leonardroepcke.files.disk.Outcome
import io.github.leonardroepcke.files.disk.PartJournal
import io.github.leonardroepcke.files.disk.Stopped
import io.github.leonardroepcke.files.disk.Transfer
import io.github.leonardroepcke.files.disk.Trashed
import io.github.leonardroepcke.files.disk.deleteTree
import io.github.leonardroepcke.files.disk.measure
import io.github.leonardroepcke.files.disk.reasonOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class Action { COPY, MOVE, ZIP, UNZIP, SAVE, ERASE }

data class Running(val id: Long, val action: Action, val count: Int, val total: Long = 0, val done: Long = 0, val name: String = "") {
    val part: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

sealed interface Event {
    data class Finished(val action: Action, val outcome: Outcome) : Event
    data class Deleted(val trashed: List<Trashed>, val failures: List<Failure>) : Event
    data class Restored(val count: Int, val failures: List<Failure>) : Event
}

class Jobs(private val context: Context, private val scope: CoroutineScope, private val library: Library) {
    private val list = MutableStateFlow(emptyList<Running>())
    private val stopped = ConcurrentHashMap.newKeySet<Long>()
    private val ids = AtomicLong()
    private val turn = Mutex()
    private val outbox = Channel<Event>(Channel.UNLIMITED)
    private val journal = Journal(context)
    private val transfer = Transfer(library.trash, journal)

    val running: StateFlow<List<Running>> = list.asStateFlow()
    val events = outbox.receiveAsFlow()

    init {
        scope.launch(Dispatchers.IO) { turn.withLock { journal.cleanUp() } }
    }

    fun copy(steps: List<Step>) = run(Action.COPY, steps.map { it.source }, steps.map { it.target }, steps.size) {
        transfer.copy(steps, it)
    }

    fun move(steps: List<Step>) = run(Action.MOVE, steps.map { it.source }, steps.flatMap { listOf(it.target, it.source) }, steps.size) {
        transfer.move(steps, it)
    }

    fun zip(sources: List<String>, target: String) = run(Action.ZIP, sources, listOf(target), sources.size) {
        transfer.zip(sources, File(target), it)
    }

    fun unzip(archive: String) = run(Action.UNZIP, emptyList(), listOf(archive), 1) {
        transfer.unzip(File(archive), File(parentOf(archive)), it)
    }

    fun save(items: List<Incoming>, folder: String) = run(Action.SAVE, emptyList(), listOf(child(folder, "")), items.size) {
        transfer.save(items, File(folder), it)
    }

    fun erase(items: List<Trashed>) = run(Action.ERASE, items.map { it.file.path }, emptyList(), items.size) {
        transfer.erase(items, it)
    }

    fun stop(id: Long) {
        stopped += id
    }

    fun stopAll() = list.value.forEach { stop(it.id) }

    fun trash(paths: List<String>) {
        library.dropNow(paths)
        scope.launch(Dispatchers.IO) {
            val result = library.trash.put(paths, System.currentTimeMillis())
            library.refreshParents(paths)
            outbox.send(Event.Deleted(result.trashed, result.failures))
        }
    }

    fun restore(items: List<Trashed>) {
        scope.launch(Dispatchers.IO) {
            val failures = items.mapNotNull { item ->
                try {
                    library.trash.restore(item)
                    null
                } catch (error: IOException) {
                    Failure(item.original, reasonOf(error))
                }
            }
            library.refreshParents(items.map { it.original })
            library.start()
            outbox.send(Event.Restored(items.size - failures.size, failures))
        }
    }

    private fun run(action: Action, sources: List<String>, touched: List<String>, count: Int, work: (Meter) -> Outcome) {
        if (count == 0) return
        val id = ids.incrementAndGet()
        list.update { it + Running(id, action, count) }
        context.startForegroundService(Intent(context, JobService::class.java))
        scope.launch(Dispatchers.IO) {
            val outcome = turn.withLock { perform(id, sources, work) }
            library.refreshParents(touched)
            library.start()
            list.update { all -> all.filterNot { it.id == id } }
            stopped -= id
            outbox.send(Event.Finished(action, outcome))
        }
    }

    private fun perform(id: Long, sources: List<String>, work: (Meter) -> Outcome): Outcome = try {
        val total = measure(sources, Meter({ id in stopped })).bytes
        change(id) { it.copy(total = total) }
        var shownAt = 0L
        work(
            Meter({ id in stopped }) { done, name ->
                val time = SystemClock.elapsedRealtime()
                if (time - shownAt >= 100) {
                    shownAt = time
                    change(id) { it.copy(done = done, name = name) }
                }
            },
        )
    } catch (_: Stopped) {
        Outcome(stopped = true)
    } catch (error: IOException) {
        Outcome(failures = listOf(Failure(sources.firstOrNull().orEmpty(), reasonOf(error))))
    }

    private fun change(id: Long, next: (Running) -> Running) = list.update { all -> all.map { if (it.id == id) next(it) else it } }
}

private class Journal(context: Context) : PartJournal {
    private val folder = File(context.noBackupFilesDir, "parts").apply { mkdirs() }

    override fun add(path: String) = record(path).writeText(path)

    override fun remove(path: String) {
        record(path).delete()
    }

    fun cleanUp() = folder.listFiles().orEmpty().forEach { record ->
        try {
            deleteTree(File(record.readText()))
            record.delete()
        } catch (error: IOException) {
            Log.w("Files", "An unfinished copy could not be removed", error)
        }
    }

    private fun record(path: String) = File(folder, File(path).name)
}
