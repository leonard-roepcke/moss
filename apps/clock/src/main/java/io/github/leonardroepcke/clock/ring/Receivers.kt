package io.github.leonardroepcke.clock.ring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.leonardroepcke.clock.clock
import io.github.leonardroepcke.clock.core.ClockState
import io.github.leonardroepcke.clock.core.fire
import io.github.leonardroepcke.clock.core.ringingLabels

private fun ringIfDue(context: Context, state: ClockState) {
    if (state.ringingLabels(System.currentTimeMillis()).isEmpty()) return
    context.startForegroundService(Intent(context, RingService::class.java))
}

class RingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmIds = intent.getLongArrayExtra(EXTRA_ALARMS)?.toSet().orEmpty()
        context.clock.update { it.fire(alarmIds) }
        ringIfDue(context, context.clock.state.value)
    }
}

class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> {
                context.clock.rememberClock()
                context.clock.update { it.copy(ringingAlarms = emptySet()) }
            }
            Intent.ACTION_TIME_CHANGED -> context.clock.followClock()
            else -> context.clock.update { it }
        }
        ringIfDue(context, context.clock.state.value)
    }
}
