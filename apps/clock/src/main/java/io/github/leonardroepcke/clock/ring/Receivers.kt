package io.github.leonardroepcke.clock.ring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.leonardroepcke.clock.clock
import io.github.leonardroepcke.clock.core.ClockState
import io.github.leonardroepcke.clock.core.dueAlarms
import io.github.leonardroepcke.clock.core.fire
import io.github.leonardroepcke.clock.core.ringingLabels
import java.time.ZoneId

private fun ringIfDue(context: Context, state: ClockState) {
    if (state.ringingLabels(System.currentTimeMillis()).isEmpty()) return
    context.startForegroundService(Intent(context, RingService::class.java))
}

class RingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val since = intent.getLongExtra(EXTRA_SINCE, now)
        context.clock.update { it.fire(it.dueAlarms(since, now, ZoneId.systemDefault())) }
        ringIfDue(context, context.clock.state.value)
        context.clock.settle()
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
            else -> context.clock.refresh()
        }
        ringIfDue(context, context.clock.state.value)
        context.clock.settle()
    }
}
