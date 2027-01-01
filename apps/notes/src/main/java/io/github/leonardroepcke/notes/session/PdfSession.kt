package io.github.leonardroepcke.notes.session

import android.content.Context
import android.os.SystemClock
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.github.leonardroepcke.notes.core.History
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.pdf.PdfEdits
import io.github.leonardroepcke.notes.core.pdf.PdfPage
import io.github.leonardroepcke.notes.data.FileStore
import io.github.leonardroepcke.notes.data.NotesRepository
import io.github.leonardroepcke.notes.pdf.PageRenderer
import io.github.leonardroepcke.notes.pdf.PageSize
import io.github.leonardroepcke.notes.pdf.PdfContent
import io.github.leonardroepcke.notes.pdf.PdfFonts
import io.github.leonardroepcke.notes.pdf.PdfLimit
import io.github.leonardroepcke.notes.pdf.needsPassword
import io.github.leonardroepcke.notes.pdf.readPdf
import io.github.leonardroepcke.notes.pdf.startEdits
import io.github.leonardroepcke.notes.pdf.unlock
import io.github.leonardroepcke.notes.pdf.writeCleanView
import io.github.leonardroepcke.notes.pdf.writePdf
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PdfView(val renderer: PageRenderer, val sizes: List<PageSize>, val version: Int, val fields: Map<String, String> = emptyMap())

class PdfSession(private val context: Context, file: OpenedFile, store: FileStore, notes: NotesRepository) : FileSession(file, store, notes) {
    val view = MutableStateFlow<PdfView?>(null)
    val content = MutableStateFlow<PdfContent?>(null)
    val history = MutableStateFlow<History<PdfEdits>?>(null)
    val wrongPassword = MutableStateFlow(false)
    val fieldProblem = MutableStateFlow(false)
    val canEdit: Boolean get() = content.value?.limits?.contains(PdfLimit.PROTECTED) == false && !unlocked
    private val folder = File(context.cacheDir, "pdf/${file.id}")
    private val base = File(folder, "base.pdf")
    private val fonts = PdfFonts(File("/system/fonts/Roboto-Regular.ttf"))
    private var unlocked = false
    private var version = 0
    private var refresh: Job? = null

    override suspend fun load() {
        withContext(Dispatchers.IO) {
            folder.deleteRecursively()
            folder.mkdirs()
            store.work(file.id).copyTo(base, overwrite = true)
        }
        val first = withContext(Dispatchers.IO) { openView(base) }
        if (first == null) {
            withContext(Dispatchers.IO) { PDFBoxResourceLoader.init(context) }
            if (!withContext(Dispatchers.IO) { needsPassword(base) }) throw IOException("The PDF is damaged")
            stage.value = Stage.Locked
            return
        }
        show(first)
        prepareEditing()
    }

    private fun openView(source: File): PdfView? = try {
        val renderer = PageRenderer(source)
        val first = renderer.size(0)
        PdfView(renderer, List(renderer.count) { if (it < EAGER_SIZES) renderer.size(it) else first }, ++version)
    } catch (_: SecurityException) {
        null
    } catch (error: IOException) {
        android.util.Log.w("Notes", "The platform cannot show this PDF", error)
        null
    }

    private fun show(next: PdfView) {
        val old = view.value
        view.value = next
        if (history.value == null) history.value = History(PdfEdits(next.sizes.indices.map { PdfPage(it) }))
        stage.value = Stage.Ready
        if (old != null) scope.launch(Dispatchers.IO) { old.renderer.close() }
        if (next.sizes.size > EAGER_SIZES) scope.launch { readSizes(next) }
    }

    private suspend fun readSizes(of: PdfView) {
        val sizes = withContext(Dispatchers.IO) { of.sizes.indices.map { of.renderer.size(it) } }
        if (view.value === of && sizes != of.sizes) view.value = PdfView(of.renderer, sizes, of.version, of.fields)
    }

    private suspend fun prepareEditing() {
        val found = try {
            withContext(Dispatchers.IO) {
                PDFBoxResourceLoader.init(context)
                readPdf(base)
            }
        } catch (error: IOException) {
            android.util.Log.w("Notes", "The PDF can only be read", error)
            return
        }
        history.value = History(startEdits(found))
        content.value = found
        if (found.needsCleanView) renewView(emptyMap())
    }

    private suspend fun renewView(fields: Map<String, String>) {
        val target = File(folder, "view-${version + 1}.pdf")
        val next = withContext(Dispatchers.IO) {
            writeCleanView(base, fields, target)
            openView(target).also { target.delete() }
        } ?: return
        show(PdfView(next.renderer, next.sizes, next.version, fields))
    }

    fun openWith(password: String) {
        scope.launch {
            val open = File(folder, "open.pdf")
            val opened = try {
                withContext(Dispatchers.IO) {
                    unlock(base, password, open)
                    openView(open).also { open.delete() }
                }
            } catch (_: IOException) {
                null
            }
            wrongPassword.value = opened == null
            unlocked = opened != null
            opened?.let(::show)
        }
    }

    fun change(group: Any? = null, edit: (PdfEdits) -> PdfEdits) {
        val before = history.value?.takeIf { canEdit } ?: return
        val next = edit(before.now)
        if (next == before.now) return
        history.value = before.push(next, group, SystemClock.elapsedRealtime())
        changed(before.now, next)
    }

    fun undo() = travel(History<PdfEdits>::undo)

    fun redo() = travel(History<PdfEdits>::redo)

    private fun travel(step: (History<PdfEdits>) -> History<PdfEdits>) {
        val before = history.value ?: return
        val next = step(before)
        history.value = next
        changed(before.now, next.now)
    }

    private fun changed(before: PdfEdits, after: PdfEdits) {
        touch()
        if (before.fields == after.fields) return
        refresh?.cancel()
        refresh = scope.launch {
            delay(REFRESH_DELAY_MILLIS)
            try {
                renewView(after.fields)
            } catch (error: IOException) {
                android.util.Log.w("Notes", "A form field was refused", error)
                fieldProblem.value = true
                undo()
            }
        }
    }

    override fun snapshot(): (File) -> Unit {
        val edits = history.value?.now
        return { target -> if (edits != null) writePdf(base, edits, target, fonts) }
    }

    override fun release() {
        view.value?.renderer?.close()
        folder.deleteRecursively()
    }

    private companion object {
        const val EAGER_SIZES = 4
        const val REFRESH_DELAY_MILLIS = 150L
    }
}
