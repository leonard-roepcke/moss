package io.github.leonardroepcke.cards.remind

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.leonardroepcke.cards.MainActivity
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.cards
import io.github.leonardroepcke.cards.core.nextReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import java.time.ZonedDateTime

private const val CHANNEL = "reminder"
private const val NOTICE = 1
private const val SYNC_MILLIS = 7_000L

data class ReminderSetting(val enabled: Boolean, val time: LocalTime)

class Reminder(private val context: Context) {
    private val prefs = context.getSharedPreferences("reminder", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val current = MutableStateFlow(
        ReminderSetting(prefs.getBoolean("enabled", false), LocalTime.ofSecondOfDay(prefs.getInt("time", 18 * 3600).toLong())),
    )

    val setting: StateFlow<ReminderSetting> = current.asStateFlow()

    fun change(setting: ReminderSetting) {
        current.value = setting
        prefs.edit().putBoolean("enabled", setting.enabled).putInt("time", setting.time.toSecondOfDay()).apply()
        plan()
    }

    fun plan() {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarms.cancel(pending)
        if (!setting.value.enabled) return
        val at = nextReminder(ZonedDateTime.now(), setting.value.time)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), pending)
    }

    fun allowed(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun clear() = manager.cancel(NOTICE)

    suspend fun remind() {
        if (!setting.value.enabled) return
        withTimeoutOrNull(SYNC_MILLIS) { context.cards.repository.sync() }
        val state = context.cards.repository.today()
        if (!allowed() || state.reviewedToday || state.day.cards.isEmpty()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reminder), NotificationManager.IMPORTANCE_LOW),
        )
        manager.notify(NOTICE, notice(state.day.cards.size))
    }

    private fun notice(count: Int): Notification = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_cards)
        .setContentTitle(context.resources.getQuantityString(R.plurals.cards_for_today, count, count))
        .setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.cards
        app.reminder.plan()
        if (intent.action != null) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                app.reminder.remind()
            } finally {
                pending.finish()
            }
        }
    }
}
