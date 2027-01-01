package io.github.leonardroepcke.cpr.beat

import android.content.Context
import android.media.AudioManager
import android.os.VibrationEffect
import android.os.Vibrator
import io.github.leonardroepcke.cpr.core.SAMPLE_RATE
import io.github.leonardroepcke.cpr.core.Sound
import io.github.leonardroepcke.cpr.core.Timeline
import io.github.leonardroepcke.cpr.core.after
import io.github.leonardroepcke.cpr.core.at
import kotlin.concurrent.thread

private const val LONGEST_SLEEP_MILLIS = 50L
private const val LATE_FRAMES = SAMPLE_RATE / 10
private const val SAVE_EVERY_NANOS = 10_000_000_000L
private const val CALL_VOLUME = 0.3f
private val inCall = setOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)

class Pulse(
    context: Context,
    private val audio: AudioManager,
    private val player: Player,
    private val timeline: () -> Timeline?,
    private val save: () -> Unit,
) {
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val effects = Sound.entries.associateWith(::effectOf)
    @Volatile private var running = false

    fun start() {
        running = true
        thread(name = "cpr-pulse", priority = Thread.MAX_PRIORITY) { follow() }
    }

    fun stop() {
        running = false
        vibrator.cancel()
    }

    private fun follow() {
        var done = -1L
        var savedAt = 0L
        while (running) {
            val current = timeline() ?: return
            val heard = player.heardFrame()
            val beat = current.at(heard)
            val next = if (beat.frame > done) beat else current.after(beat)
            val waiting = (next.frame - heard) * 1000 / SAMPLE_RATE
            if (waiting > 0) {
                Thread.sleep(minOf(waiting, LONGEST_SLEEP_MILLIS))
                continue
            }
            done = next.frame
            if (running && heard - next.frame < LATE_FRAMES) vibrator.vibrate(effects.getValue(next.cue.sound), alarmSound)
            player.setVolume(if (audio.mode in inCall) CALL_VOLUME else 1f)
            if (System.nanoTime() - savedAt > SAVE_EVERY_NANOS) savedAt = System.nanoTime().also { save() }
        }
    }

    private fun effectOf(sound: Sound): VibrationEffect = when (sound) {
        Sound.Tick -> VibrationEffect.createOneShot(40, 140)
        Sound.Accent -> VibrationEffect.createOneShot(80, 255)
        Sound.FirstOfLast, Sound.SecondOfLast, Sound.Last ->
            VibrationEffect.createWaveform(longArrayOf(0, 50, 60, 50), intArrayOf(0, 255, 0, 255), -1)
        Sound.Breath -> VibrationEffect.createOneShot(450, 255)
    }
}
