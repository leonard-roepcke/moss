package io.github.leonardroepcke.cpr.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.leonardroepcke.cpr.core.Mode
import io.github.leonardroepcke.cpr.core.SessionRecord
import io.github.leonardroepcke.cpr.core.modeOf
import io.github.leonardroepcke.cpr.core.with
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors

class SessionStore(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "sessions.json"))
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor()
    private val current = MutableStateFlow(emptyList<SessionRecord>())

    val records: StateFlow<List<SessionRecord>> = current.asStateFlow()

    var mode: Mode
        get() = modeOf(settings.getString("mode", null))
        set(value) = settings.edit().putString("mode", value.key).apply()

    var askedForNotices: Boolean
        get() = settings.getBoolean("askedForNotices", false)
        set(value) = settings.edit().putBoolean("askedForNotices", value).apply()

    init {
        worker.execute { current.value = load() }
    }

    fun save(record: SessionRecord) = change { it.with(record) }

    fun remove(startedAt: Long) = change { records -> records.filter { it.startedAt != startedAt } }

    fun checkInterrupted(answer: (Boolean) -> Unit) = worker.execute { answer(current.value.firstOrNull()?.finished == false) }

    private fun change(update: (List<SessionRecord>) -> List<SessionRecord>) = worker.execute {
        current.value = update(current.value)
        write()
    }

    private fun write() {
        try {
            val stream = file.startWrite()
            stream.write(encodeRecords(current.value).encodeToByteArray())
            file.finishWrite(stream)
        } catch (error: IOException) {
            Log.e("Cpr", "The session could not be saved", error)
        }
    }

    private fun load(): List<SessionRecord> = try {
        decodeRecords(file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        emptyList()
    } catch (error: IOException) {
        Log.e("Cpr", "Saved sessions could not be read", error)
        emptyList()
    } catch (error: JSONException) {
        Log.e("Cpr", "Saved sessions are unreadable, starting empty", error)
        file.baseFile.copyTo(File(context.filesDir, "sessions.broken.json"), overwrite = true)
        emptyList()
    }
}
