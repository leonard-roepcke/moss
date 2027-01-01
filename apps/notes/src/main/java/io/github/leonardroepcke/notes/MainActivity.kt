package io.github.leonardroepcke.notes

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.leonardroepcke.moss.ui.MossTheme
import io.github.leonardroepcke.notes.ui.DeskScreen

class MainActivity : ComponentActivity() {
    private val desk: Desk by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) follow(intent) else resume(savedInstanceState)
        setContent { MossTheme { DeskScreen(desk) } }
    }

    private fun resume(saved: Bundle) {
        if (desk.place.value != Place.Shelf) return
        val note = saved.getLong(NOTE)
        val file = saved.getLong(FILE)
        if (note != 0L) desk.openNote(note)
        if (file != 0L) desk.openKnown(file)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> receive(intent)
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data?.let(::open)
        }
    }

    private fun receive(intent: Intent) {
        val stream = streamOf(intent)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (stream != null) {
            desk.openUri(stream)
        } else if (!text.isNullOrBlank()) {
            desk.newNote(listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), text).joinToString("\n"))
        }
    }

    @Suppress("DEPRECATION")
    private fun streamOf(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.TIRAMISU
        ) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    private fun open(uri: Uri) {
        if (uri.scheme != "moss") return desk.openUri(uri)
        when (uri.path) {
            "/new" -> desk.offerNote(uri.getQueryParameter("text").orEmpty())
            "/open" -> uri.getQueryParameter("uri")?.let { desk.openUri(Uri.parse(it)) }
        }
    }

    override fun onStop() {
        super.onStop()
        desk.pause()
    }

    override fun onStart() {
        super.onStart()
        desk.notes.refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        when (val place = desk.place.value) {
            is Place.Writing -> outState.putLong(NOTE, place.id)
            is Place.Reading -> outState.putLong(FILE, place.session.file.id)
            else -> Unit
        }
    }

    private companion object {
        const val NOTE = "note"
        const val FILE = "file"
    }
}
