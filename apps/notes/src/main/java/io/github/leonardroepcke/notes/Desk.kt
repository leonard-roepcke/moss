package io.github.leonardroepcke.notes

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.leonardroepcke.notes.core.FileKind
import io.github.leonardroepcke.notes.core.Item
import io.github.leonardroepcke.notes.core.Note
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.find
import io.github.leonardroepcke.notes.core.office.FileProblem
import io.github.leonardroepcke.notes.core.office.Problem
import io.github.leonardroepcke.notes.session.FileSession
import io.github.leonardroepcke.notes.session.PdfSession
import io.github.leonardroepcke.notes.session.SheetSession
import io.github.leonardroepcke.notes.session.WordSession
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface Place {
    data object Shelf : Place

    data class Writing(val id: Long, val offered: String? = null) : Place

    class Reading(val session: FileSession) : Place

    data object Opening : Place
}

class Message(val text: Int, val action: Int? = null, val onAction: () -> Unit = {})

class Desk(application: Application) : AndroidViewModel(application) {
    val notes = application.app.notes
    val files = application.app.files
    val place = MutableStateFlow<Place>(Place.Shelf)
    val query = MutableStateFlow("")
    val message = MutableStateFlow<Message?>(null)
    val problem = MutableStateFlow<Problem?>(null)
    val items: StateFlow<List<Item>> = combine(notes.shelf, query) { shelf, words -> find(shelf.items, words, notes::body) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, notes.shelf.value.items)

    fun newNote(text: String = "") {
        leave()
        val id = notes.newId()
        notes.hold(id)
        if (text.isNotBlank()) notes.save(id, text)
        place.value = Place.Writing(id)
    }

    fun offerNote(text: String) {
        leave()
        val id = notes.newId()
        notes.hold(id)
        place.value = Place.Writing(id, text)
    }

    fun openNote(id: Long) {
        leave()
        notes.hold(id)
        place.value = Place.Writing(id)
    }

    fun show(item: Item) = when (item) {
        is Note -> openNote(item.id)
        is OpenedFile -> openKnown(item.id)
    }

    fun openKnown(id: Long) = openFile { files.refresh(id) }

    fun openUri(uri: Uri) = openFile { files.open(uri) }

    private fun openFile(find: suspend () -> OpenedFile?) {
        leave()
        place.value = Place.Opening
        viewModelScope.launch {
            val found = try {
                find()
            } catch (error: FileProblem) {
                problem.value = error.problem
                null
            } catch (error: IOException) {
                Log.w("Notes", "The file could not be opened", error)
                problem.value = Problem.UNREADABLE
                null
            }
            if (place.value == Place.Opening) place.value = found?.let { Place.Reading(startSession(it)) } ?: Place.Shelf
        }
    }

    private fun startSession(file: OpenedFile): FileSession = when (file.kind) {
        FileKind.PDF -> PdfSession(getApplication(), file, files, notes)
        FileKind.WORD -> WordSession(file, files, notes)
        FileKind.SHEET -> SheetSession(file, files, notes)
    }.also(FileSession::start)

    private fun leave() {
        when (val here = place.value) {
            is Place.Writing -> notes.release(here.id)
            is Place.Reading -> here.session.close()
            else -> Unit
        }
    }

    fun back() {
        leave()
        place.value = Place.Shelf
    }

    fun abandon(text: String) {
        back()
        message.value = Message(R.string.draft_kept, R.string.save_note) { newNote(text) }
    }

    fun remove(item: Item) {
        val here = place.value
        if ((here as? Place.Writing)?.id == item.id || (here as? Place.Reading)?.session?.file?.id == item.id) back()
        message.value = when (item) {
            is Note -> Message(R.string.note_deleted, R.string.undo) { notes.restore(item) }.also { notes.delete(item.id) }
            is OpenedFile -> {
                val latest = notes.shelf.value.file(item.id) ?: item
                Message(R.string.file_removed, R.string.undo) { files.restore(latest) }.also { files.remove(latest) }
            }
        }
    }

    fun restoreFirst(file: OpenedFile) {
        leave()
        place.value = Place.Opening
        viewModelScope.launch {
            files.restoreFirst(file.id)
            message.value = Message(R.string.restored)
            openKnown(file.id)
        }
    }

    fun export(file: OpenedFile, target: Uri) {
        (place.value as? Place.Reading)?.session?.flush()
        viewModelScope.launch {
            message.value = try {
                files.export(file.id, target)
                Message(R.string.copy_saved)
            } catch (error: IOException) {
                Log.w("Notes", "The copy could not be saved", error)
                Message(R.string.copy_failed)
            }
        }
    }

    fun pause() {
        (place.value as? Place.Reading)?.session?.flush()
    }

    override fun onCleared() = leave()
}
