package io.github.leonardroepcke.cpr

import android.Manifest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import io.github.leonardroepcke.cpr.beat.SessionService
import io.github.leonardroepcke.cpr.core.Mode
import io.github.leonardroepcke.cpr.ui.CprScreen
import io.github.leonardroepcke.moss.ui.MossTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val askForNotices = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        volumeControlStream = AudioManager.STREAM_ALARM
        lifecycleScope.launch { cpr.metronome.session.collect { if (it != null) setShowWhenLocked(true) } }
        setContent { MossTheme { CprScreen(cpr.metronome, cpr.store, ::start, ::stop) } }
    }

    override fun onStop() {
        super.onStop()
        setShowWhenLocked(cpr.metronome.session.value != null)
    }

    private fun start(mode: Mode) {
        cpr.metronome.start(mode)
        SessionService.start(this)
    }

    private fun stop() {
        cpr.metronome.stop()
        SessionService.end(this)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || cpr.store.askedForNotices) return
        cpr.store.askedForNotices = true
        askForNotices.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
