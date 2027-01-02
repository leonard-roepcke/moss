package io.github.leonardroepcke.cpr.beat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import io.github.leonardroepcke.cpr.MainActivity
import io.github.leonardroepcke.cpr.R
import io.github.leonardroepcke.cpr.cpr

private const val CHANNEL = "session"
private const val NOTICE_ID = 1

class SessionService : Service() {
    private lateinit var wake: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.running_session), NotificationManager.IMPORTANCE_LOW))
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cpr:session")
        wake.setReferenceCounted(false)
        wake.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) cpr.metronome.stop()
        showForeground()
        if (cpr.metronome.session.value != null) return START_STICKY
        if (intent == null) resumeInterrupted(startId) else stopSelf(startId)
        return START_STICKY
    }

    override fun onDestroy() {
        wake.release()
        super.onDestroy()
    }

    private fun resumeInterrupted(startId: Int) {
        val main = Handler(Looper.getMainLooper())
        cpr.store.checkInterrupted { interrupted ->
            main.post {
                if (interrupted) cpr.metronome.start(cpr.store.mode)
                if (cpr.metronome.session.value != null) showForeground() else stopSelf(startId)
            }
        }
    }

    private fun showForeground() {
        val notice = notice()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTICE_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTICE_ID, notice)
        }
    }

    private fun notice(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, SessionService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_cpr)
            .setContentTitle(getString(R.string.session_runs))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setWhen(cpr.metronome.session.value?.startedAt ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return builder.build()
    }

    companion object {
        const val STOP = "stop"

        fun start(context: Context) = context.startForegroundService(Intent(context, SessionService::class.java))

        fun end(context: Context) = context.startService(Intent(context, SessionService::class.java).setAction(STOP))
    }
}
