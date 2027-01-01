package io.github.leonardroepcke.cpr.beat

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import io.github.leonardroepcke.cpr.core.Mode
import io.github.leonardroepcke.cpr.core.Session
import io.github.leonardroepcke.cpr.core.SessionRecord
import io.github.leonardroepcke.cpr.core.Timeline
import io.github.leonardroepcke.cpr.core.Tones
import io.github.leonardroepcke.cpr.core.record
import io.github.leonardroepcke.cpr.core.switchTo
import io.github.leonardroepcke.cpr.data.SessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class Metronome(private val context: Context, private val store: SessionStore) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val tones = Tones()
    private val current = MutableStateFlow<Session?>(null)
    private val finished = MutableStateFlow<SessionRecord?>(null)
    private var player: Player? = null
    private var pulse: Pulse? = null
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(alarmSound)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { }
        .build()

    val session: StateFlow<Session?> = current.asStateFlow()
    val last: StateFlow<SessionRecord?> = finished.asStateFlow()

    fun heardFrame(): Long = player?.heardFrame() ?: 0

    @Synchronized
    fun start(mode: Mode) {
        if (current.value != null) return
        current.value = Session(System.currentTimeMillis(), System.nanoTime(), Timeline(mode))
        val started = Player(tones) { current.value?.timeline }.also { it.start() }
        player = started
        pulse = Pulse(context, audio, started, { current.value?.timeline }, ::save).also { it.start() }
        audio.requestAudioFocus(focus)
    }

    @Synchronized
    fun change(mode: Mode) {
        val running = player ?: return
        current.update { it?.copy(timeline = it.timeline.switchTo(mode, running.firstChangeableFrame)) }
    }

    @Synchronized
    fun stop() {
        val session = current.value ?: return
        val record = session.record(System.nanoTime(), heardFrame(), true)
        pulse?.stop()
        player?.stop()
        finished.value = record
        current.value = null
        player = null
        pulse = null
        store.save(record)
        audio.abandonAudioFocusRequest(focus)
    }

    @Synchronized
    private fun save() {
        val session = current.value ?: return
        store.save(session.record(System.nanoTime(), heardFrame(), false))
    }
}
