package io.github.leonardroepcke.store

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.leonardroepcke.moss.ui.MossTheme
import io.github.leonardroepcke.store.core.Entry
import io.github.leonardroepcke.store.ui.StoreScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var offline by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) refresh()
        setContent {
            val entries by store.repository.entries.collectAsStateWithLifecycle()
            MossTheme { StoreScreen(entries, offline, ::install, ::open, ::uninstall, ::refresh) }
        }
    }

    override fun onResume() {
        super.onResume()
        store.repository.readInstalled()
    }

    private fun refresh() {
        lifecycleScope.launch { offline = !store.repository.refresh() }
    }

    private fun install(entries: List<Entry>) {
        store.scope.launch { entries.sortedBy { it.listing.packageName == packageName }.forEach { store.installer.install(it) } }
    }

    private fun open(entry: Entry) {
        packageManager.getLaunchIntentForPackage(entry.listing.packageName)?.let(::startActivity)
    }

    private fun uninstall(entry: Entry) = startActivity(Intent(Intent.ACTION_DELETE, "package:${entry.listing.packageName}".toUri()))
}
