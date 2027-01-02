package io.github.leonardroepcke.clock.ring

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import io.github.leonardroepcke.clock.clock
import io.github.leonardroepcke.clock.core.ringingLabels
import io.github.leonardroepcke.clock.core.silence
import io.github.leonardroepcke.clock.core.snooze

class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val now = System.currentTimeMillis()
        when (intent?.action) {
            STOP -> clock.update { it.silence(now) }
            SNOOZE -> clock.update { it.snooze(SNOOZE_MILLIS, now) }
        }
        val labels = clock.state.value.ringingLabels(now)
        showForeground(labels)
        if (labels.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (player == null && tone == null) startNoise()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        tone?.release()
        getSystemService(Vibrator::class.java).cancel()
        super.onDestroy()
    }

    private fun showForeground(labels: List<String>) {
        val notice = Notices(this).ringing(labels)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTICE_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(NOTICE_ID, notice)
        }
    }

    private fun startNoise() {
        val sound = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        player = soundPlayer(sound)
        if (player == null) {
            tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME).apply { startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD) }
        }
        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 500), 0), sound)
        handler.postDelayed({
            clock.update { it.silence(System.currentTimeMillis()) }
            stopSelf()
        }, LONGEST_RING_MILLIS)
    }

    private fun soundPlayer(sound: AudioAttributes): MediaPlayer? {
        val fresh = MediaPlayer()
        return runCatching {
            fresh.setAudioAttributes(sound)
            fresh.setDataSource(this, Settings.System.DEFAULT_ALARM_ALERT_URI)
            fresh.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            fresh.isLooping = true
            fresh.prepare()
            fresh.start()
            fresh
        }.getOrElse { error ->
            Log.w("Clock", "Alarm sound is not readable, using a tone", error)
            fresh.release()
            null
        }
    }

    companion object {
        const val STOP = "stop"
        const val SNOOZE = "snooze"
        private const val NOTICE_ID = 1
        private const val SNOOZE_MILLIS = 10 * 60_000L
        private const val LONGEST_RING_MILLIS = 15 * 60_000L
    }
}
