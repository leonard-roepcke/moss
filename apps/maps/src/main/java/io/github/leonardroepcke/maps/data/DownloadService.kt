package io.github.leonardroepcke.maps.data

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import io.github.leonardroepcke.maps.nav.Notices
import io.github.leonardroepcke.maps.services
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notices = Notices(this)
        val first = services.downloads.all.value.values.firstOrNull { !it.failed }
        ServiceCompat.startForeground(this, Notices.DOWNLOAD, notices.download(first), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (!watching) {
            watching = true
            scope.launch { watch(notices) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() = scope.cancel()

    private suspend fun watch(notices: Notices) {
        services.downloads.all.onEach { downloads ->
            val running = downloads.values.firstOrNull { !it.failed }
            if (running == null) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else {
                notices.show(Notices.DOWNLOAD, notices.download(running))
                delay(500)
            }
        }.collect()
    }
}
