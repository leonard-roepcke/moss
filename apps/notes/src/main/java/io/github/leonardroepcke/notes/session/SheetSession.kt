package io.github.leonardroepcke.notes.session

import io.github.leonardroepcke.notes.core.History
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.office.OfficePackage
import io.github.leonardroepcke.notes.core.sheet.Address
import io.github.leonardroepcke.notes.core.sheet.Refusal
import io.github.leonardroepcke.notes.core.sheet.SheetLimit
import io.github.leonardroepcke.notes.core.sheet.Workbook
import io.github.leonardroepcke.notes.data.FileStore
import io.github.leonardroepcke.notes.data.NotesRepository
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SheetSession(file: OpenedFile, store: FileStore, notes: NotesRepository) : FileSession(file, store, notes) {
    val history = MutableStateFlow<History<Workbook>?>(null)
    val limits = MutableStateFlow<Set<SheetLimit>>(emptySet())
    private val turn = Mutex()
    private var source: OfficePackage? = null

    override suspend fun load() {
        val book = withContext(Dispatchers.Default) { Workbook.open(OfficePackage(store.work(file.id)).also { source = it }).withMissingValues() }
        history.value = History(book)
        stage.value = Stage.Ready
        limits.value = withContext(Dispatchers.Default) { book.limits() }
        withContext(Dispatchers.Default) { book.prepare() }
    }

    fun refusal(address: Address, text: String): Refusal? = history.value?.now?.refusal(address, text)

    fun type(address: Address, text: String) {
        scope.launch {
            turn.withLock {
                val before = history.value ?: return@launch
                val next = withContext(Dispatchers.Default) { before.now.type(address, text, Locale.getDefault()) }
                history.value = before.push(next, null, 0)
                touch()
            }
        }
    }

    fun undo() = travel(History<Workbook>::undo)

    fun redo() = travel(History<Workbook>::redo)

    private fun travel(step: (History<Workbook>) -> History<Workbook>) {
        history.value = step(history.value ?: return)
        touch()
    }

    override fun snapshot(): (File) -> Unit {
        val book = history.value?.now
        return { target -> book?.toPackage()?.let { writeOffice(it, target) { copy -> Workbook.open(copy) } } }
    }

    override fun release() {
        source?.close()
    }
}
