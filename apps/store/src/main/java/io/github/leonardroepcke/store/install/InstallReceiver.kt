package io.github.leonardroepcke.store.install

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.leonardroepcke.store.R
import io.github.leonardroepcke.store.core.Work
import io.github.leonardroepcke.store.store

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_PACKAGE) ?: return
        val repository = context.store.repository
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> confirmation(intent)?.let { confirm(context, name, it) }
            PackageInstaller.STATUS_SUCCESS -> {
                repository.setWork(name, null)
                repository.readInstalled()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> repository.setWork(name, null)
            else -> repository.setWork(name, Work.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed"))
        }
    }

    private fun confirmation(intent: Intent): Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(Intent.EXTRA_INTENT)
    }

    private fun confirm(context: Context, name: String, question: Intent) {
        question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
            context.startActivity(question)
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("updates", context.getString(R.string.updates), NotificationManager.IMPORTANCE_LOW))
        val title = context.getString(R.string.update_ready, context.store.repository.entry(name)?.listing?.name ?: name)
        val notice = Notification.Builder(context, "updates")
            .setSmallIcon(R.drawable.ic_store)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, name.hashCode(), question, PendingIntent.FLAG_IMMUTABLE))
            .build()
        manager.notify(name.hashCode(), notice)
    }
}
