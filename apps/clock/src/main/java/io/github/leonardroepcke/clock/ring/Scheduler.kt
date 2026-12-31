package io.github.leonardroepcke.clock.ring

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.leonardroepcke.clock.MainActivity
import io.github.leonardroepcke.clock.core.ClockState
import io.github.leonardroepcke.clock.core.Ring
import io.github.leonardroepcke.clock.core.upcoming
import java.time.ZoneId

const val EXTRA_ALARMS = "alarms"

class Scheduler(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)

    fun plan(state: ClockState) {
        val now = System.currentTimeMillis()
        val rings = state.upcoming(now, ZoneId.systemDefault()).filter { it.at > now }
        val first = rings.firstOrNull()
        if (first == null) {
            manager.cancel(ringIntent(emptyList()))
            return
        }
        val alarmIds = rings.takeWhile { it.at == first.at }.filterIsInstance<Ring.OfAlarm>().map { it.alarm.id }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.setAlarmClock(AlarmManager.AlarmClockInfo(first.at, open), ringIntent(alarmIds))
    }

    private fun ringIntent(alarmIds: List<Long>): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, RingReceiver::class.java).putExtra(EXTRA_ALARMS, alarmIds.toLongArray()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
