package io.github.leonardroepcke.gallery.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.leonardroepcke.gallery.core.Library
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONException
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.Executors

class LibraryStore(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "library.json"))
    private val writer = Executors.newSingleThreadExecutor()
    private val current = MutableStateFlow(Library())
    private var saved = Library()

    val state: StateFlow<Library> = current.asStateFlow()

    fun open() {
        saved = load()
        current.value = saved
    }

    fun update(change: (Library) -> Library) {
        current.update(change)
        writer.execute(::save)
    }

    private fun load(): Library = try {
        decodeLibrary(file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        Library()
    } catch (error: JSONException) {
        Log.e("Gallery", "Saved albums are unreadable, starting empty", error)
        file.baseFile.copyTo(File(context.filesDir, "library.broken.json"), overwrite = true)
        Library()
    }

    private fun save() {
        val latest = current.value
        if (latest == saved) return
        val stream = file.startWrite()
        stream.write(encodeLibrary(latest).encodeToByteArray())
        file.finishWrite(stream)
        saved = latest
    }
}
