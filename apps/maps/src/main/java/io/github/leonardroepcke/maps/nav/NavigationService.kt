package io.github.leonardroepcke.maps.nav

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import io.github.leonardroepcke.maps.services
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

private const val LONGEST_DRIVE_MILLIS = 12 * 3600 * 1000L

class NavigationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            services.navigator.stop()
            return START_NOT_STICKY
        }
        val notices = Notices(this)
        val notification = notices.navigation(services.navigator.trek.value)
        ServiceCompat.startForeground(this, Notices.NAVIGATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        if (awake != null) return START_NOT_STICKY
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maps:navigation")
            .apply { acquire(LONGEST_DRIVE_MILLIS) }
        services.positions.start(USER)
        scope.launch { services.positions.current.filterNotNull().collect(services.navigator::move) }
        scope.launch { services.navigator.trek.filterNotNull().drop(1).collect { notices.show(Notices.NAVIGATION, notices.navigation(it)) } }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        services.positions.stop(USER)
        awake?.takeIf { it.isHeld }?.release()
        awake = null
    }

    companion object {
        const val STOP = "stop"
        private const val USER = "navigation"
    }
}
