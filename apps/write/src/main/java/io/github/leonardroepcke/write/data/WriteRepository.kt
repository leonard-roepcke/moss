package io.github.leonardroepcke.write.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.leonardroepcke.write.core.Answer
import io.github.leonardroepcke.write.core.Entry
import io.github.leonardroepcke.write.core.Quota
import io.github.leonardroepcke.write.core.Request
import io.github.leonardroepcke.write.core.Target
import io.github.leonardroepcke.write.core.Tone
import io.github.leonardroepcke.write.core.answerTo
import io.github.leonardroepcke.write.core.remember
import io.github.leonardroepcke.write.engine.Engine
import io.github.leonardroepcke.write.engine.EngineException
import io.github.leonardroepcke.write.engine.Progress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.File
import java.io.FileNotFoundException

data class Settings(
    val engineId: String,
    val keepHistory: Boolean = true,
    val tone: Tone = Tone.NEUTRAL,
    val target: Target = Target.AUTO,
)

private const val CACHE_SIZE = 40
private const val WARM_MILLIS = 240_000L

@OptIn(ExperimentalCoroutinesApi::class)
class WriteRepository(context: Context, val engines: List<Engine>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val file = AtomicFile(File(context.filesDir, "history.json"))
    private val stored = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val keys = Keys(context.getSharedPreferences("keys", Context.MODE_PRIVATE))
    private val currentSettings = MutableStateFlow(loadSettings())
    private val currentHistory = MutableStateFlow<List<Entry>>(emptyList())
    private val currentKey = MutableStateFlow<String?>(null)
    private val currentQuotas = MutableStateFlow<Map<String, Quota>>(emptyMap())
    private val recent = MutableStateFlow<List<Entry>>(emptyList())
    private val loaded = scope.launch(writer) { currentHistory.value = loadHistory() }

    @Volatile
    private var warmedAt = 0L

    val settings: StateFlow<Settings> = currentSettings.asStateFlow()
    val history: StateFlow<List<Entry>> = currentHistory.asStateFlow()
    val quotas: StateFlow<Map<String, Quota>> = currentQuotas.asStateFlow()
    val key: StateFlow<String?> = currentKey.asStateFlow()
    val keyLoaded = scope.launch { currentKey.value = keys.read(engine().keyName) }

    fun engine(): Engine = engines.first { it.id == currentSettings.value.engineId }

    fun known(request: Request): Answer? = recent.value.answerTo(request) ?: currentHistory.value.answerTo(request)

    fun ask(request: Request, key: String): Flow<Progress> {
        val engine = engine()
        return engine.run(request, key).onEach { progress ->
            when (progress) {
                is Progress.Limits -> currentQuotas.update { it + (engine.id to progress.quota) }
                is Progress.Done -> store(request, progress.answer)
                is Progress.Partial -> Unit
            }
        }
    }

    fun warmUp() {
        val key = currentKey.value ?: return
        val now = System.currentTimeMillis()
        if (now - warmedAt < WARM_MILLIS) return
        warmedAt = now
        scope.launch {
            try {
                engine().check(key)
            } catch (error: EngineException) {
                warmedAt = 0
                Log.i("Write", "Could not connect in advance: ${error.problem}")
            }
        }
    }

    suspend fun saveKey(key: String) = withContext(Dispatchers.IO) {
        engine().check(key)
        keys.save(engine().keyName, key)
        currentKey.value = key
    }

    fun removeKey() {
        currentKey.value = null
        currentQuotas.value = emptyMap()
        keys.remove(engine().keyName)
    }

    fun change(update: (Settings) -> Settings) {
        currentSettings.update(update)
        val now = currentSettings.value
        stored.edit()
            .putString("engine", now.engineId)
            .putBoolean("history", now.keepHistory)
            .putString("tone", now.tone.name)
            .putString("target", now.target.name)
            .apply()
    }

    fun delete(id: Long) {
        val request = currentHistory.value.firstOrNull { it.id == id }?.request
        recent.update { list -> list.filterNot { it.request == request } }
        changeHistory { list -> list.filterNot { it.id == id } }
    }

    fun deleteAll() {
        recent.value = emptyList()
        changeHistory { emptyList() }
    }

    private fun store(request: Request, answer: Answer) {
        val now = System.currentTimeMillis()
        recent.update { list -> (listOf(Entry(now, now, request, answer)) + list).take(CACHE_SIZE) }
        if (currentSettings.value.keepHistory) changeHistory { it.remember(request, answer, now) }
    }

    private fun changeHistory(change: (List<Entry>) -> List<Entry>) {
        scope.launch(writer) {
            loaded.join()
            currentHistory.update(change)
            val stream = file.startWrite()
            stream.write(encodeHistory(currentHistory.value).encodeToByteArray())
            file.finishWrite(stream)
        }
    }

    private fun loadSettings(): Settings {
        val saved = stored.getString("engine", null)
        return Settings(
            engines.firstOrNull { it.id == saved }?.id ?: engines.first().id,
            stored.getBoolean("history", true),
            named(stored.getString("tone", null), Tone.NEUTRAL),
            named(stored.getString("target", null), Target.AUTO),
        )
    }

    private fun loadHistory(): List<Entry> = try {
        decodeHistory(file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        emptyList()
    } catch (error: JSONException) {
        Log.e("Write", "Saved history is unreadable, starting empty: ${error.javaClass.simpleName}")
        emptyList()
    }
}
