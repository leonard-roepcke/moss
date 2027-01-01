package io.github.leonardroepcke.clock.ring

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.leonardroepcke.clock.MainActivity
import io.github.leonardroepcke.clock.core.ClockState
import io.github.leonardroepcke.clock.core.upcoming
import java.time.ZoneId

const val EXTRA_SINCE = "since"

class Scheduler(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)

    fun plan(state: ClockState): Long? {
        val now = System.currentTimeMillis()
        val first = state.upcoming(now, ZoneId.systemDefault()).firstOrNull { it.at > now }
        if (first == null) {
            manager.cancel(ringIntent(now))
            return null
        }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.setAlarmClock(AlarmManager.AlarmClockInfo(first.at, open), ringIntent(first.at))
        return first.at
    }

    private fun ringIntent(at: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, RingReceiver::class.java).putExtra(EXTRA_SINCE, at),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
