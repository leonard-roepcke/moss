package io.github.leonardroepcke.files.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.leonardroepcke.files.MainActivity
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.jobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CHANNEL = "progress"
private const val NOTICE = 1
private const val STOP = "stop"

class JobService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notices by lazy { getSystemService(NotificationManager::class.java) }
    private var lastStart = 0

    override fun onCreate() {
        super.onCreate()
        notices.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.progress), NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTICE, notice(jobs.running.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        scope.launch {
            jobs.running.collect { running ->
                if (running.isEmpty()) stopSelf(lastStart) else notices.notify(NOTICE, notice(running))
                delay(500)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        startForeground(NOTICE, notice(jobs.running.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == STOP) jobs.stopAll()
        if (jobs.running.value.isEmpty()) stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        jobs.stopAll()
        stopSelf()
    }

    override fun onDestroy() = scope.cancel()

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notice(running: List<Running>): Notification {
        val first = running.firstOrNull()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, JobService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val part = first?.part
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_files)
            .setContentTitle(first?.let { titleOf(this, it) } ?: getString(R.string.progress))
            .setContentText(first?.name.orEmpty())
            .setProgress(100, ((part ?: 0f) * 100).toInt(), part == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.cancel), stop).build())
            .build()
    }
}

fun titleOf(context: Context, running: Running): String {
    val title = when (running.action) {
        Action.COPY -> R.plurals.copying
        Action.MOVE -> R.plurals.moving
        Action.ZIP -> R.plurals.zipping
        Action.UNZIP -> R.plurals.unzipping
        Action.SAVE -> R.plurals.saving
        Action.ERASE -> R.plurals.erasing
    }
    return context.resources.getQuantityString(title, running.count, running.count)
}
