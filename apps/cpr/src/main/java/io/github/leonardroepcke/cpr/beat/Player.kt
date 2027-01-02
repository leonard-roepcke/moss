package io.github.leonardroepcke.cpr.beat

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import io.github.leonardroepcke.cpr.core.SAMPLE_RATE
import io.github.leonardroepcke.cpr.core.Timeline
import io.github.leonardroepcke.cpr.core.Tones
import io.github.leonardroepcke.cpr.core.render
import kotlin.concurrent.thread

private const val CHUNK_FRAMES = 480
private const val BUFFER_FRAMES = 19_200
private const val SILENT_STEP_FRAMES = SAMPLE_RATE / 10
private const val STEPS_BEFORE_RETRY = 10
private const val ANCHOR_AGE_NANOS = 250_000_000L

val alarmSound: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ALARM)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()

private data class Anchor(val frame: Long, val nanos: Long)

class Player(private val tones: Tones, private val timeline: () -> Timeline?) {
    @Volatile private var running = false
    @Volatile private var volume = 1f
    @Volatile private var anchor: Anchor? = null
    @Volatile private var track: AudioTrack? = null

    @Volatile var written = 0L
        private set

    val firstChangeableFrame: Long get() = written + 2 * CHUNK_FRAMES

    fun start() {
        running = true
        thread(name = "cpr-audio") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            while (running) playUntilBroken()
        }
    }

    fun stop() {
        running = false
        try {
            track?.pause()
            track?.flush()
        } catch (error: IllegalStateException) {
            Log.w("Cpr", "The audio track was already closed", error)
        }
    }

    fun setVolume(value: Float) {
        if (value == volume) return
        volume = value
        track?.setVolume(value)
    }

    fun heardFrame(nowNanos: Long = System.nanoTime()): Long {
        val known = anchor ?: return 0
        return (known.frame + (nowNanos - known.nanos) * SAMPLE_RATE / 1_000_000_000).coerceIn(0, written)
    }

    private fun playUntilBroken() {
        val opened = open() ?: return playSilently()
        try {
            opened.setVolume(volume)
            opened.play()
            track = opened
            feed(opened, written)
        } catch (error: IllegalStateException) {
            Log.w("Cpr", "The audio track stopped, opening a new one", error)
        } finally {
            track = null
            opened.release()
        }
    }

    private fun feed(opened: AudioTrack, origin: Long) {
        val stamp = AudioTimestamp()
        while (running) {
            val current = timeline() ?: return
            val samples = render(current, tones, written, CHUNK_FRAMES)
            val count = opened.write(samples, 0, samples.size)
            if (count < 0) return
            written += count
            follow(opened, origin, stamp)
        }
    }

    private fun follow(opened: AudioTrack, origin: Long, stamp: AudioTimestamp) {
        val now = System.nanoTime()
        val known = anchor
        if (known != null && known.frame >= origin && now - known.nanos < ANCHOR_AGE_NANOS) return
        if (opened.getTimestamp(stamp) && stamp.framePosition > 0) anchor = Anchor(origin + stamp.framePosition, stamp.nanoTime)
    }

    private fun playSilently() = repeat(STEPS_BEFORE_RETRY) {
        if (!running) return
        anchor = Anchor(written, System.nanoTime())
        written += SILENT_STEP_FRAMES
        Thread.sleep(SILENT_STEP_FRAMES * 1000L / SAMPLE_RATE)
    }

    private fun open(): AudioTrack? = try {
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val smallest = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        AudioTrack.Builder()
            .setAudioAttributes(alarmSound)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(smallest, BUFFER_FRAMES * 2))
            .build()
    } catch (error: UnsupportedOperationException) {
        Log.e("Cpr", "No audio output, continuing with screen and vibration", error)
        null
    }
}
