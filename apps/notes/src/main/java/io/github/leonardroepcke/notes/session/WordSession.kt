package io.github.leonardroepcke.notes.session

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import io.github.leonardroepcke.notes.core.History
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.office.OfficePackage
import io.github.leonardroepcke.notes.core.word.ListKind
import io.github.leonardroepcke.notes.core.word.Mark
import io.github.leonardroepcke.notes.core.word.WordDocument
import io.github.leonardroepcke.notes.core.word.WordLimit
import io.github.leonardroepcke.notes.data.FileStore
import io.github.leonardroepcke.notes.data.NotesRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

data class Caret(val paragraph: Long, val offset: Int)

private const val MAX_IMAGE_SIDE = 1600

class WordSession(file: OpenedFile, store: FileStore, notes: NotesRepository) : FileSession(file, store, notes) {
    val history = mutableStateOf<History<WordDocument>?>(null)
    val limits = MutableStateFlow<Set<WordLimit>>(emptySet())
    private var source: OfficePackage? = null

    override suspend fun load() {
        val document = withContext(Dispatchers.Default) {
            val opened = OfficePackage(store.work(file.id)).also { source = it }
            WordDocument.open(opened).also { it.blocks.size + it.labels.size }
        }
        history.value = History(document)
        stage.value = Stage.Ready
        limits.value = withContext(Dispatchers.Default) { document.limits() }
    }

    private fun change(group: Any?, edit: (WordDocument) -> WordDocument) {
        val before = history.value ?: return
        val next = edit(before.now)
        if (next === before.now) return
        history.value = before.push(next, group, SystemClock.elapsedRealtime())
        touch()
    }

    fun type(id: Long, start: Int, end: Int, insert: String, marks: Map<Mark, Boolean>) = change("type-$id") { document ->
        marks.entries.fold(document.type(id, start, end, insert)) { next, (mark, enabled) ->
            next.mark(id, start, start + insert.length, mark, enabled)
        }
    }

    fun mark(id: Long, start: Int, end: Int, mark: Mark, enabled: Boolean) = change(null) { it.mark(id, start, end, mark, enabled) }

    fun split(id: Long, at: Int): Caret? {
        var caret: Caret? = null
        change(null) { document -> document.split(id, at).let { (next, added) -> next.also { caret = Caret(added, 0) } } }
        return caret
    }

    fun join(id: Long): Caret? {
        var caret: Caret? = null
        change(null) { document ->
            val joined = document.joinWithPrevious(id)
            if (joined != null) caret = Caret(joined.second, joined.third)
            joined?.first ?: document
        }
        return caret
    }

    fun nextHeading(id: Long) = change(null) { document ->
        val level = document.heading(id)
        document.withHeading(id, if (level == null || level == 0) 1 else (level + 1).takeIf { it <= 3 })
    }

    fun toggleList(id: Long, kind: ListKind) = change(null) { it.withListKind(id, if (it.listKind(id) == kind) ListKind.NONE else kind) }

    fun undo() = travel(History<WordDocument>::undo)

    fun redo() = travel(History<WordDocument>::redo)

    private fun travel(step: (History<WordDocument>) -> History<WordDocument>) {
        val before = history.value ?: return
        history.value = step(before)
        touch()
    }

    suspend fun picture(part: String): Bitmap? = withContext(Dispatchers.Default) {
        val bytes = history.value?.now?.part(part) ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val scale = generateSequence(1) { it * 2 }.first { maxOf(bounds.outWidth, bounds.outHeight) / it <= MAX_IMAGE_SIDE }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = scale })
    }

    override fun snapshot(): (File) -> Unit {
        val document = history.value?.now
        return { target -> document?.toPackage()?.let { writeOffice(it, target) { copy -> WordDocument.open(copy) } } }
    }

    override fun release() {
        source?.close()
    }
}

fun writeOffice(content: OfficePackage, target: File, read: (OfficePackage) -> Unit) {
    content.writeTo(target)
    content.verify(target)
    OfficePackage(target).use(read)
}
