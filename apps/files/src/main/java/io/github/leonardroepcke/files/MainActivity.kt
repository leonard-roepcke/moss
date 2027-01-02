package io.github.leonardroepcke.files

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import io.github.leonardroepcke.files.ui.AccessScreen
import io.github.leonardroepcke.files.ui.FilesModel
import io.github.leonardroepcke.files.ui.FilesUi
import io.github.leonardroepcke.files.ui.incomingFrom
import io.github.leonardroepcke.files.ui.screenOf
import io.github.leonardroepcke.moss.link.mossLink
import io.github.leonardroepcke.moss.ui.MossTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val KEEP = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

class MainActivity : ComponentActivity() {
    private val model: FilesModel by viewModels()
    private val askForNotices = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val askForStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.resume() }
    private val chooseFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree -> if (tree != null) keep(tree) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model.loadPicked()
        if (savedInstanceState == null) handle(intent)
        setContent {
            MossTheme {
                FilesUi(
                    model,
                    access = { AccessScreen(model.picked, ::askForAccess, { chooseFolder.launch(null) }, model::go, ::forget) },
                    onLongWork = ::askForNotifications,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.resume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        intent.mossLink("files")?.takeIf { it.action == "show" }?.let { link -> link["path"]?.let(model::openPath) ?: model.home() }
        when (intent.action) {
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> lifecycleScope.launch {
                val items = withContext(Dispatchers.IO) { incomingFrom(this@MainActivity, intent) }
                if (items.isNotEmpty()) model.receive(items)
            }
        }
    }

    private fun askForAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return askForStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askForNotices.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun keep(tree: Uri) {
        contentResolver.takePersistableUriPermission(tree, KEEP)
        model.loadPicked()
        model.go(screenOf(tree))
    }

    private fun forget(tree: Uri) {
        contentResolver.releasePersistableUriPermission(tree, KEEP)
        model.loadPicked()
    }
}
