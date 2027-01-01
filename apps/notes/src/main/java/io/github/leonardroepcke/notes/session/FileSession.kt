package io.github.leonardroepcke.notes.session

import android.util.Log
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.office.Problem
import io.github.leonardroepcke.notes.data.FileStore
import io.github.leonardroepcke.notes.data.NotesRepository
import io.github.leonardroepcke.notes.data.Saved
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SAVE_DELAY_MILLIS = 1200L

sealed interface Stage {
    data object Loading : Stage

    data object Ready : Stage

    data object Locked : Stage

    data class Failed(val problem: Problem) : Stage
}

enum class SaveStatus { UNTOUCHED, SAVING, SAVED, SAVED_AS_COPY, FAILED }

abstract class FileSession(val file: OpenedFile, protected val store: FileStore, protected val notes: NotesRepository) {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val stage = MutableStateFlow<Stage>(Stage.Loading)
    val status = MutableStateFlow(if (file.isEdited) SaveStatus.SAVED_AS_COPY else SaveStatus.UNTOUCHED)
    private var timer: Job? = null
    private var dirty = false

    protected abstract suspend fun load()

    protected abstract fun snapshot(): (File) -> Unit

    protected abstract fun release()

    fun start() {
        scope.launch {
            try {
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("Notes", "The file could not be opened", error)
                stage.value = Stage.Failed(Problem.UNREADABLE)
            } catch (error: OutOfMemoryError) {
                Log.e("Notes", "The file is too large", error)
                stage.value = Stage.Failed(Problem.TOO_LARGE)
            }
        }
    }

    protected fun touch() {
        dirty = true
        status.value = SaveStatus.SAVING
        timer?.cancel()
        timer = scope.launch {
            delay(SAVE_DELAY_MILLIS)
            save(toSource = false)
        }
    }

    private fun save(toSource: Boolean) {
        val write = if (dirty) snapshot() else null
        dirty = false
        notes.scope.launch { saveNow(write, toSource) }
    }

    private suspend fun saveNow(write: ((File) -> Unit)?, toSource: Boolean) {
        val result = try {
            if (write != null) {
                val fresh = store.fresh(file.id)
                write(fresh)
                store.commit(file.id, fresh)
            }
            if (toSource) store.pushToSource(file.id) else null
        } catch (error: Exception) {
            Log.e("Notes", "Saving failed, the last good version is kept", error)
            withContext(Dispatchers.Main) {
                dirty = write != null
                status.value = SaveStatus.FAILED
            }
            return
        }
        withContext(Dispatchers.Main) { if (!dirty && status.value != SaveStatus.UNTOUCHED) status.value = shown(result) }
    }

    private fun shown(result: Saved?): SaveStatus {
        val toSource = result == Saved.TO_SOURCE || (result == null && notes.shelf.value.file(file.id)?.let(store::canWriteSource) == true)
        return if (toSource) SaveStatus.SAVED else SaveStatus.SAVED_AS_COPY
    }

    fun flush() {
        timer?.cancel()
        save(toSource = true)
    }

    fun close() {
        flush()
        notes.scope.launch { withContext(Dispatchers.Main) { scope.cancel() } }.invokeOnCompletion { release() }
    }
}
