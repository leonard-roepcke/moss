package io.github.leonardroepcke.maps.nav

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.leonardroepcke.maps.MainActivity
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.maps.core.distanceText
import io.github.leonardroepcke.maps.data.Download

class Notices(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        listOf("navigation" to R.string.navigation, "download" to R.string.downloads).forEach { (id, name) ->
            val channel = NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_LOW)
            channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            manager.createNotificationChannel(channel)
        }
    }

    fun show(id: Int, notification: Notification) = manager.notify(id, notification)

    fun download(download: Download?): Notification = builder("download")
        .setContentTitle(context.getString(R.string.downloading, download?.name.orEmpty()))
        .setProgress(100, ((download?.share ?: 0f) * 100).toInt(), download == null)
        .build()

    fun navigation(state: Trek?): Notification {
        val stop = PendingIntent.getService(
            context,
            1,
            Intent(context, NavigationService::class.java).setAction(NavigationService.STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when {
            state == null -> context.getString(R.string.navigation)
            state.progress.arrived -> context.getString(R.string.arrived)
            else -> "${distanceText(state.toNext)} · ${state.next.instruction}"
        }
        return builder("navigation").setContentTitle(text)
            .setContentText(state?.let { context.getString(R.string.arrival_at, it.arrivalText()) })
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.stop), stop).build())
            .build()
    }

    private fun builder(channel: String): Notification.Builder {
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
    }

    companion object {
        const val NAVIGATION = 1
        const val DOWNLOAD = 2
    }
}
