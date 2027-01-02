package io.github.leonardroepcke.maps.nav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

enum class Voice { OFF, STARTING, READY, MISSING }

class Speaker(private val context: Context, private val onVoice: (Voice) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(sound).build()
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null

    private val release = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {
            Log.i("Maps", "Speaking")
        }

        override fun onDone(id: String?) {
            audio.abandonAudioFocusRequest(focus)
        }

        @Deprecated("Replaced by the version with a code")
        override fun onError(id: String?) = onDone(id)

        override fun onError(id: String?, code: Int) = onDone(id)
    }

    fun start() {
        if (engine != null) return
        onVoice(Voice.STARTING)
        var created: TextToSpeech? = null
        created = TextToSpeech(context) { status -> main.post { if (created != null && engine === created) prepare(status) } }
        engine = created
    }

    fun say(text: String) {
        val voice = engine ?: return
        if (!ready) {
            waiting = text
            return
        }
        audio.requestAudioFocus(focus)
        voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, "turn")
    }

    fun stop() {
        engine?.shutdown()
        engine = null
        ready = false
        waiting = null
        audio.abandonAudioFocusRequest(focus)
        onVoice(Voice.OFF)
    }

    private fun prepare(status: Int) {
        val voice = engine
        val language = voice?.takeIf { status == TextToSpeech.SUCCESS }?.setLanguage(if (germanPhone()) Locale.GERMANY else Locale.US)
        if (language == null || language < TextToSpeech.LANG_AVAILABLE) {
            engine?.shutdown()
            engine = null
            onVoice(Voice.MISSING)
            return
        }
        voice.setAudioAttributes(sound)
        voice.setOnUtteranceProgressListener(release)
        ready = true
        onVoice(Voice.READY)
        waiting?.let(::say)
        waiting = null
    }
}

fun germanPhone(): Boolean = Locale.getDefault().language == "de"
