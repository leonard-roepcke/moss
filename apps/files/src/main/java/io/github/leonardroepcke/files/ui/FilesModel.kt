package io.github.leonardroepcke.files.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.leonardroepcke.files.FilesApp
import io.github.leonardroepcke.files.core.Choice
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.Plan
import io.github.leonardroepcke.files.core.Screen
import io.github.leonardroepcke.files.core.checkPlan
import io.github.leonardroepcke.files.core.child
import io.github.leonardroepcke.files.core.decodeScreen
import io.github.leonardroepcke.files.core.encodeScreen
import io.github.leonardroepcke.files.core.freeName
import io.github.leonardroepcke.files.core.isInside
import io.github.leonardroepcke.files.core.nameOf
import io.github.leonardroepcke.files.core.stackFor
import io.github.leonardroepcke.files.core.stemOf
import io.github.leonardroepcke.files.core.steps
import io.github.leonardroepcke.files.data.hasFullAccess
import io.github.leonardroepcke.files.data.internalRoot
import io.github.leonardroepcke.files.disk.Failure
import io.github.leonardroepcke.files.disk.Incoming
import io.github.leonardroepcke.files.disk.Reason
import io.github.leonardroepcke.files.disk.Trashed
import io.github.leonardroepcke.files.disk.existsHere
import io.github.leonardroepcke.files.disk.renameTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface Pending {
    data class Transfer(val sources: List<String>, val move: Boolean) : Pending
    data class Save(val items: List<Incoming>) : Pending
}

sealed interface Dialog {
    data class NewFolder(val parent: String) : Dialog
    data class Rename(val item: Item) : Dialog
    data class Details(val items: List<Item>) : Dialog
    data class Unzip(val item: Item) : Dialog
    data class Failed(val failures: List<Failure>) : Dialog
    data class Erase(val items: List<Trashed>) : Dialog
    data class Conflict(
        val sources: List<String>,
        val folder: String,
        val move: Boolean,
        val plan: Plan,
        val choices: Map<String, Choice> = emptyMap(),
    ) : Dialog {
        val open: List<String> get() = plan.conflicts.filter { it !in choices }
    }
}

class FilesModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as FilesApp
    val library = app.library
    val jobs = app.jobs
    val thumbnails = app.thumbnails

    val stack = mutableStateListOf<Screen>().apply { addAll(saved.get<Array<String>>("stack")?.map(::decodeScreen) ?: listOf(Screen.Home)) }
    val selected = mutableStateMapOf<String, Item>()
    var pending by mutableStateOf<Pending?>(null)
        private set
    var dialog by mutableStateOf<Dialog?>(null)
    var nameTaken by mutableStateOf(false)
        private set
    var trashed by mutableStateOf<List<Trashed>?>(null)
        private set
    var fullAccess by mutableStateOf(hasFullAccess(application))
        private set

    fun resume() {
        fullAccess = hasFullAccess(app)
        if (fullAccess) library.start()
    }

    fun go(screen: Screen) {
        selected.clear()
        if (stack.last() != screen) stack += screen
        remember()
    }

    fun back() {
        when {
            selected.isNotEmpty() -> selected.clear()
            stack.size > 1 -> stack.removeAt(stack.lastIndex)
            else -> pending = null
        }
        remember()
    }

    fun home() = show(listOf(Screen.Home))

    fun jumpTo(path: String) {
        val at = stack.indexOf(Screen.Folder(path))
        if (at >= 0) show(stack.take(at + 1)) else show(stackFor(path, roots()))
    }

    fun openPath(path: String) {
        viewModelScope.launch {
            val folder = withContext(Dispatchers.IO) { folderAt(path) }
            if (folder != null) show(stackFor(folder, roots() + internalRoot()))
        }
    }

    private fun folderAt(path: String): String? = try {
        val file = File(path).canonicalFile
        if (file.isDirectory) file.path else file.parent
    } catch (_: IOException) {
        null
    }

    private fun roots() = library.volumes.value.map { it.path }

    private fun show(screens: List<Screen>) {
        selected.clear()
        stack.clear()
        stack.addAll(screens)
        remember()
    }

    private fun remember() {
        saved["stack"] = stack.map(::encodeScreen).toTypedArray()
    }

    fun toggle(item: Item) {
        if (selected.remove(item.path) == null) selected[item.path] = item
    }

    fun select(items: List<Item>) = selected.putAll(items.associateBy { it.path })

    fun trashSelected() {
        val paths = selected.keys.toList()
        selected.clear()
        jobs.trash(paths)
    }

    fun pickUp(move: Boolean) {
        pending = Pending.Transfer(selected.keys.toList(), move)
        selected.clear()
    }

    fun receive(items: List<Incoming>) {
        pending = Pending.Save(items)
        home()
    }

    fun drop() {
        pending = null
    }

    fun putDown(folder: String) {
        val job = pending ?: return
        pending = null
        when (job) {
            is Pending.Save -> jobs.save(job.items, folder)
            is Pending.Transfer -> viewModelScope.launch {
                val plan = withContext(Dispatchers.IO) { checkPlan(job.sources, folder, job.move) { existsHere(File(it)) } }
                val inside = job.sources.filter { isInside(folder, it) }
                if (inside.isNotEmpty()) dialog = Dialog.Failed(inside.map { Failure(it, Reason.INTO_ITSELF) })
                val question = Dialog.Conflict(job.sources, folder, job.move, plan)
                if (question.open.isEmpty()) transfer(question) else dialog = question
            }
        }
    }

    fun decide(question: Dialog.Conflict, choice: Choice, forAll: Boolean) {
        val answered = if (forAll) question.open else question.open.take(1)
        val next = question.copy(choices = question.choices + answered.associateWith { choice })
        dialog = null
        if (next.open.isEmpty()) transfer(next) else dialog = next
    }

    private fun transfer(ready: Dialog.Conflict) {
        val steps = steps(ready.sources, ready.folder, ready.plan, ready.choices)
        if (ready.move) jobs.move(steps) else jobs.copy(steps)
    }

    fun zipSelected() {
        val paths = selected.keys.toList()
        val folder = File(paths.first()).parentFile ?: return
        selected.clear()
        viewModelScope.launch(Dispatchers.IO) {
            val base = if (paths.size == 1) stemOf(nameOf(paths.first())) else folder.name.takeIf { it != "0" } ?: "Files"
            jobs.zip(paths, child(folder.path, freeName("$base.zip", folder = false) { existsHere(File(folder, it)) }))
        }
    }

    fun createFolder(parent: String, name: String) = change(File(parent, name)) { target ->
        if (!target.mkdir()) throw IOException("Cannot create ${target.path}")
    }

    fun rename(item: Item, name: String) {
        val source = File(item.path)
        change(File(item.parent, name), allowed = name.equals(item.entry.name, ignoreCase = true)) { target ->
            renameTo(source, target)
            library.dropNow(listOf(item.path))
        }
    }

    private fun change(target: File, allowed: Boolean = false, work: (File) -> Unit) {
        nameTaken = false
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) {
                if (!allowed && existsHere(target)) return@withContext null
                attempt { work(target) }.also { library.refreshParents(listOf(target.path)) }
            }
            if (done == null) nameTaken = true else dialog = null
            if (done == false) dialog = Dialog.Failed(listOf(Failure(target.path, Reason.OTHER)))
            selected.clear()
            library.start()
        }
    }

    private fun attempt(work: () -> Unit): Boolean = try {
        work()
        true
    } catch (_: IOException) {
        false
    }

    fun clearNameError() {
        nameTaken = false
    }

    fun loadTrash() {
        viewModelScope.launch { trashed = withContext(Dispatchers.IO) { library.trash.list(roots()) } }
    }

    fun restore(items: List<Trashed>) {
        trashed = trashed.orEmpty() - items.toSet()
        jobs.restore(items)
    }

    fun erase(items: List<Trashed>) {
        trashed = trashed.orEmpty() - items.toSet()
        jobs.erase(items)
    }

    var picked by mutableStateOf<List<Uri>>(emptyList())
        private set

    fun loadPicked() {
        picked = app.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }
    }
}
