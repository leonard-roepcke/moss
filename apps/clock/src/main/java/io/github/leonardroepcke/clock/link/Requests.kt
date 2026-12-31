package io.github.leonardroepcke.clock.link

import android.content.Intent
import android.os.BadParcelableException
import android.provider.AlarmClock
import io.github.leonardroepcke.clock.core.Request
import io.github.leonardroepcke.clock.core.alarmRequest
import io.github.leonardroepcke.clock.core.calendarDays
import io.github.leonardroepcke.clock.core.requestOf
import io.github.leonardroepcke.clock.core.timeOf
import io.github.leonardroepcke.clock.core.timerRequest
import io.github.leonardroepcke.moss.link.mossLink

fun readRequest(intent: Intent): Request? {
    if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    return try {
        when (intent.action) {
            Intent.ACTION_MAIN -> null
            Intent.ACTION_VIEW -> intent.mossLink("clock")?.let(::requestOf)
            AlarmClock.ACTION_SET_TIMER -> readTimer(intent)
            AlarmClock.ACTION_SET_ALARM -> readAlarm(intent)
            AlarmClock.ACTION_SHOW_ALARMS -> Request.Alarms
            else -> Request.Timers
        }
    } catch (_: BadParcelableException) {
        null
    }
}

private fun readTimer(intent: Intent): Request =
    timerRequest(intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0).toLong(), intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))

private fun readAlarm(intent: Intent): Request {
    val time = timeOf(intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1), intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0))
    val days: List<Any?> = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty()
    return alarmRequest(time, calendarDays(days.filterIsInstance<Int>()), intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))
}
