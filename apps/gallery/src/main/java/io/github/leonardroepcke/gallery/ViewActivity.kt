package io.github.leonardroepcke.gallery

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.ui.ActionBar
import io.github.leonardroepcke.gallery.ui.BarAction
import io.github.leonardroepcke.gallery.ui.DetailsSheet
import io.github.leonardroepcke.gallery.ui.Icons
import io.github.leonardroepcke.gallery.ui.Viewer
import io.github.leonardroepcke.gallery.ui.ViewerTop
import io.github.leonardroepcke.gallery.ui.outsideEntries
import io.github.leonardroepcke.gallery.ui.rememberActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ViewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val uri = intent.data
        if (uri == null || uri.scheme != "content") return finish()
        val type = intent.type
        setContent { Root { Single(gallery, uri, type, ::finish) } }
    }
}

private fun describe(context: Context, uri: Uri, type: String?): Media {
    val resolver = context.contentResolver
    val fields = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    val (name, size) = runCatching {
        resolver.query(uri, fields, null, null, null)?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to it.getLong(1) else null }
    }.getOrNull() ?: ("" to 0L)
    val mime = runCatching { resolver.getType(uri) }.getOrNull() ?: type ?: "image/*"
    return Media(-1, name, "", mime, System.currentTimeMillis(), 0, size, 0, 0, 0, 0, uri.toString())
}

@Composable
private fun Single(gallery: Gallery, uri: Uri, type: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val media by produceState<Media?>(null, uri) { value = withContext(Dispatchers.IO) { describe(context, uri, type) } }
    val messages = remember { SnackbarHostState() }
    val actions = rememberActions(gallery, messages)
    var detailed by remember { mutableStateOf(false) }
    val shown = media ?: return
    Box(Modifier.fillMaxSize()) {
        Viewer(
            gallery,
            remember(shown) { listOf(shown) },
            0,
            { null },
            { },
            onClose,
            { item, back -> ViewerTop(item, item.name, back, outsideEntries(item, actions) { detailed = true }) },
            { item -> ActionBar(listOf(BarAction(Icons.share, R.string.share, "share") { actions.share(listOf(item)) })) },
        )
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
    if (detailed) DetailsSheet(shown, actions) { detailed = false }
}
