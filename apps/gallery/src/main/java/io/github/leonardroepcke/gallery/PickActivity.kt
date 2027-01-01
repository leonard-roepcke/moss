package io.github.leonardroepcke.gallery

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.kindsWanted
import io.github.leonardroepcke.gallery.data.Access
import io.github.leonardroepcke.gallery.data.uri
import io.github.leonardroepcke.gallery.ui.IconAction
import io.github.leonardroepcke.gallery.ui.Icons
import io.github.leonardroepcke.gallery.ui.Marks
import io.github.leonardroepcke.gallery.ui.PhotoGrid
import io.github.leonardroepcke.gallery.ui.Welcome
import io.github.leonardroepcke.gallery.ui.clipOf
import io.github.leonardroepcke.gallery.ui.rememberGridState
import io.github.leonardroepcke.gallery.ui.rememberPhotoRequest
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

class PickActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val several = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intent.type)
        setContent { Root { Picker(gallery, kindsWanted(types), several, ::finish, ::answer) } }
    }

    override fun onStart() {
        super.onStart()
        gallery.refresh()
    }

    private fun answer(media: List<Media>) {
        val uris = media.map { it.uri }
        val result = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        result.clipData = clipOf(uris)
        if (uris.size == 1) result.setDataAndType(uris[0], media[0].mime)
        setResult(Activity.RESULT_OK, result)
        finish()
    }
}

@Composable
private fun Picker(gallery: Gallery, wanted: (Media) -> Boolean, several: Boolean, onCancel: () -> Unit, onPick: (List<Media>) -> Unit) {
    val access by gallery.access.collectAsStateWithLifecycle()
    val ask = rememberPhotoRequest(gallery)
    if (access == Access.NONE) return Welcome(ask)
    val listing by remember { gallery.listing(Shelf.Kinds(wanted)) }.collectAsState(null)
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val grid = rememberGridState(gallery.density)
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val shown = listing
    Box(Modifier.fillMaxSize().background(Moss.colors.background)) {
        if (shown != null) {
            PhotoGrid(gallery, shown, grid, Marks(selected, several), top, bottom, { if (several) selected = it }) { onPick(listOf(shown.cells[it])) }
            if (shown.cells.isEmpty()) Text(stringResource(R.string.nothing_here), Modifier.align(Alignment.Center), color = Moss.colors.muted)
        }
        Row(
            Modifier.fillMaxWidth().background(Moss.colors.background.copy(alpha = 0.94f)).statusBarsPadding().height(56.dp).padding(end = Space.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(Icons.close, R.string.cancel, "cancel", onClick = onCancel)
            Text(
                stringResource(if (several) R.string.choose_pictures else R.string.choose_picture),
                Modifier.weight(1f),
                color = Moss.colors.ink,
                style = Moss.type.titleLarge,
            )
            if (several && shown != null) {
                Button({ onPick(shown.cells.filter { it.id in selected }) }, Modifier.testTag("add"), selected.isNotEmpty()) {
                    Text(stringResource(R.string.add, selected.size))
                }
            }
        }
    }
}
