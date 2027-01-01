package io.github.leonardroepcke.notes.data

import android.content.Context
import android.util.Log
import io.github.leonardroepcke.notes.core.Note
import io.github.leonardroepcke.notes.core.Shelf
import io.github.leonardroepcke.notes.core.describe
import io.github.leonardroepcke.notes.core.fileNameFor
import io.github.leonardroepcke.notes.core.isNamedAfter
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

class NotesRepository(context: Context) {
    val disk: CoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    val scope = CoroutineScope(SupervisorJob() + disk)
    private val folder = File(context.filesDir, "notes").apply { mkdirs() }
    private val trash = File(context.filesDir, "trash").apply { mkdirs() }
    private val index = File(context.filesDir, "index.json")
    private val bodies = ConcurrentHashMap<Long, String>()
    private val open = ConcurrentHashMap.newKeySet<Long>()
    private val titled = ConcurrentHashMap.newKeySet<Long>()
    private val current = MutableStateFlow(load())
    private val sync = FolderSync(context, folder)

    val shelf: StateFlow<Shelf> = current.asStateFlow()
    val syncFolder: StateFlow<SyncState> = sync.state

    init {
        scope.launch {
            trash.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > TRASH_MILLIS }.forEach { it.deleteRecursively() }
            reconcile()
            synchronize()
        }
    }

    private fun load(): Shelf = try {
        if (index.exists()) decodeShelf(index.readText()) else Shelf()
    } catch (error: JSONException) {
        Log.e("Notes", "The index is unreadable and is built again", error)
        index.copyTo(File(index.parentFile, "index.broken.json"), overwrite = true)
        Shelf()
    }

    fun change(edit: (Shelf) -> Shelf) {
        current.update(edit)
        scope.launch { writeSafely(index, encodeShelf(current.value).encodeToByteArray()) }
    }

    private fun reconcile() {
        val present = folder.listFiles { file -> file.name.endsWith(".md") && !file.name.startsWith(".") }.orEmpty().associateBy { it.name }
        current.value.notes.filter { it.file !in present && it.id !in open }.forEach { missing ->
            bodies.remove(missing.id)
            change { it.without(missing.id) }
        }
        present.values.forEach(::readNote)
    }

    private fun readNote(file: File) {
        val known = current.value.notes.firstOrNull { it.file == file.name }
        if (known != null && known.id in open) return
        val text = file.readText()
        if (known != null && known.modified == file.lastModified() && known.size == file.length()) {
            bodies[known.id] = text
            return
        }
        val note = describe(known ?: Note(newId(), file.name, "", "", 0), text, file.lastModified())
        bodies[note.id] = text
        change { it.with(note) }
    }

    fun newId(): Long {
        var id = 0L
        current.update { shelf ->
            id = shelf.nextId
            shelf.copy(nextId = id + 1)
        }
        return id
    }

    fun body(id: Long): String = bodies[id].orEmpty()

    fun hasBody(id: Long): Boolean = bodies.containsKey(id) || current.value.note(id) == null

    suspend fun loadBody(id: Long): String = bodies[id] ?: withContext(disk) {
        bodies.getOrPut(id) { current.value.note(id)?.let { File(folder, it.file) }?.takeIf(File::exists)?.readText().orEmpty() }
    }

    fun hold(id: Long) {
        open += id
    }

    fun save(id: Long, text: String) {
        if (bodies[id] == text) return
        bodies[id] = text
        val now = System.currentTimeMillis()
        val taken = current.value.notes.mapTo(HashSet()) { it.file }
        val note = current.value.note(id) ?: Note(id, "", "", "", now)
        if (note.file.isEmpty() || isNamedAfter(note.file, note.title)) titled += id
        val described = describe(note, text, now)
        val named = if (note.file.isEmpty()) described.copy(file = fileNameFor(described.title, taken)) else described
        change { it.with(named) }
        scope.launch { write(id) }
    }

    private fun write(id: Long) {
        val note = current.value.note(id) ?: return
        val target = File(folder, note.file)
        writeSafely(target, body(id).encodeToByteArray())
        target.setLastModified(note.modified)
    }

    fun release(id: Long) {
        if (current.value.note(id) != null && body(id).isBlank()) delete(id)
        scope.launch {
            open -= id
            if (titled.remove(id)) rename(id)
            synchronize()
        }
    }

    private fun rename(id: Long) {
        val note = current.value.note(id) ?: return
        if (note.title.isEmpty() || isNamedAfter(note.file, note.title)) return
        val next = fileNameFor(note.title, current.value.notes.mapTo(HashSet()) { it.file } + folder.list().orEmpty())
        if (File(folder, note.file).renameTo(File(folder, next))) {
            change { shelf ->
                shelf.note(id)?.let { shelf.with(it.copy(file = next)) } ?: shelf
            }
        }
    }

    fun delete(id: Long) {
        val note = current.value.note(id) ?: return
        change { it.without(id) }
        scope.launch {
            File(folder, note.file).takeIf(File::exists)?.let { file ->
                file.setLastModified(System.currentTimeMillis())
                file.renameTo(File(trash, "$id.md"))
            }
            synchronize()
        }
    }

    fun restore(note: Note) {
        val taken = current.value.notes.mapTo(HashSet()) { it.file }
        val file = if (note.file in taken) fileNameFor(note.title, taken) else note.file
        open += note.id
        change { it.with(note.copy(file = file)) }
        scope.launch {
            File(trash, "${note.id}.md").renameTo(File(folder, file))
            File(folder, file).setLastModified(note.modified)
            open -= note.id
            synchronize()
        }
    }

    fun togglePin(id: Long) = change { it.withPin(id) }

    fun useFolder(uri: String?) {
        scope.launch {
            sync.choose(uri)
            synchronize()
        }
    }

    fun refresh() {
        scope.launch { synchronize() }
    }

    private fun synchronize() {
        val held = current.value.notes.filter { it.id in open }.mapTo(HashSet()) { it.file }
        if (sync.run(held)) reconcile()
    }

    private companion object {
        const val TRASH_MILLIS = 30 * 24 * 60 * 60 * 1000L
    }
}
