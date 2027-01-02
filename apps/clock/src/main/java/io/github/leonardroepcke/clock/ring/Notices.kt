package io.github.leonardroepcke.clock.ring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.leonardroepcke.clock.MainActivity
import io.github.leonardroepcke.clock.R
import io.github.leonardroepcke.clock.core.ClockState
import io.github.leonardroepcke.clock.core.Timer

private const val RINGING = "ringing"
private const val RUNNING = "running"
private const val TIMER_TAG = "timer"

class Notices(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var shown: Map<Long, Timer> = emptyMap()
    private val leftovers by lazy { manager.activeNotifications.filter { it.tag == TIMER_TAG }.map { it.id.toLong() }.toSet() }

    init {
        val ringing = NotificationChannel(RINGING, context.getString(R.string.channel_ringing), NotificationManager.IMPORTANCE_HIGH)
        ringing.setSound(null, null)
        val running = NotificationChannel(RUNNING, context.getString(R.string.channel_running), NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannels(listOf(ringing, running))
    }

    fun showTimers(state: ClockState) {
        val now = System.currentTimeMillis()
        val wanted = state.timers.filter { it.running && !it.ringing(now) }.associateBy { it.id }
        (leftovers + shown.keys - wanted.keys).forEach { manager.cancel(TIMER_TAG, it.toInt()) }
        wanted.filter { (id, timer) -> shown[id] != timer }.forEach { (id, timer) -> manager.notify(TIMER_TAG, id.toInt(), countdown(timer)) }
        shown = wanted
    }

    fun ringing(labels: List<String>): Notification {
        val screen = PendingIntent.getActivity(context, 1, Intent(context, RingActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(context, RINGING)
            .setSmallIcon(R.drawable.ic_clock)
            .setContentTitle(labels.joinToString())
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(action(R.string.stop, RingService.STOP))
            .addAction(action(R.string.snooze, RingService.SNOOZE))
            .build()
    }

    private fun action(title: Int, name: String): Notification.Action {
        val intent = Intent(context, RingService::class.java).setAction(name)
        val pending = PendingIntent.getService(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, context.getString(title), pending).build()
    }

    private fun countdown(timer: Timer): Notification = Notification.Builder(context, RUNNING)
        .setSmallIcon(R.drawable.ic_clock)
        .setContentTitle(timer.label.ifBlank { context.getString(R.string.timer) })
        .setWhen(timer.endsAt ?: 0)
        .setShowWhen(true)
        .setUsesChronometer(true)
        .setChronometerCountDown(true)
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()
}
