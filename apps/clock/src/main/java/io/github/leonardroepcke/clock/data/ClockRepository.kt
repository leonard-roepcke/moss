package io.github.leonardroepcke.clock.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import android.util.Log
import io.github.leonardroepcke.clock.core.ClockState
import io.github.leonardroepcke.clock.core.afterBoot
import io.github.leonardroepcke.clock.core.clockMoved
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONException
import java.io.File
import java.io.FileNotFoundException
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlin.math.abs

class ClockRepository(private val context: Context, private val onChange: (ClockState) -> Long?) {
    private val storage = context.createDeviceProtectedStorageContext()
    private val file = AtomicFile(File(storage.filesDir, "clock.json"))
    private val base by lazy { storage.getSharedPreferences("base", Context.MODE_PRIVATE) }
    private val writer = Executors.newSingleThreadExecutor()
    private val current = MutableStateFlow(load())

    val state: StateFlow<ClockState> = current.asStateFlow()

    init {
        if (base.getInt("boot", -1) != bootCount()) startBoot()
    }

    fun update(change: (ClockState) -> ClockState) {
        current.update(change)
        writer.execute(::save)
        refresh()
    }

    fun refresh() = writer.execute {
        val planned = onChange(current.value)
        base.edit().putLong("planned", planned ?: 0).apply()
    }

    fun settle() {
        writer.submit { }.get()
    }

    private fun startBoot() {
        val planned = base.getLong("planned", 0)
        current.update { it.afterBoot(planned, System.currentTimeMillis(), ZoneId.systemDefault()) }
        writer.execute(::save)
        rememberClock()
    }

    private fun rememberClock() {
        base.edit().putLong("offset", offset()).putInt("boot", bootCount()).apply()
    }

    fun followClock() {
        val moved = offset() - base.getLong("offset", offset())
        rememberClock()
        update { if (abs(moved) > TOLERANCE_MILLIS) it.clockMoved(moved) else it }
    }

    private fun offset(): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    private fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    private fun load(): ClockState = try {
        decodeState(file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        ClockState()
    } catch (error: JSONException) {
        Log.e("Clock", "Saved state is unreadable, starting empty", error)
        file.baseFile.copyTo(File(storage.filesDir, "clock.broken.json"), overwrite = true)
        ClockState()
    }

    private fun save() {
        val stream = file.startWrite()
        stream.write(encodeState(current.value).encodeToByteArray())
        file.finishWrite(stream)
    }

    private companion object {
        const val TOLERANCE_MILLIS = 500L
    }
}
