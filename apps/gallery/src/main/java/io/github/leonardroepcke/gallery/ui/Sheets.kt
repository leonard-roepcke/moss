package io.github.leonardroepcke.gallery.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.gallery.Cover
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.durationText
import io.github.leonardroepcke.gallery.core.sizeText
import io.github.leonardroepcke.gallery.data.Details
import io.github.leonardroepcke.gallery.data.readDetails
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CoverImage(gallery: Gallery, media: Media?, modifier: Modifier) {
    val picture by produceState<Bitmap?>(media?.let { gallery.thumbs.sharp(it, 384) }, media) {
        value = media?.let { gallery.thumbs.sharp(it, 384) }
        if (media == null || value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            gallery.thumbs.make(media, 384)
            gallery.thumbs.sharp(media, 384)
        }
    }
    Canvas(modifier.clip(MaterialTheme.shapes.medium).background(Moss.colors.surfaceMuted)) {
        picture?.let { drawContext.canvas.nativeCanvas.drawBitmap(it, null, Rect(0, 0, size.width.toInt(), size.height.toInt()), smooth) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumSheet(gallery: Gallery, albums: List<Cover>, onPick: (Cover) -> Unit, onNew: () -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(
        onClose,
        Modifier.semantics { testTagsAsResourceId = true },
        rememberModalBottomSheetState(true),
        containerColor = Moss.colors.surface,
    ) {
        LazyColumn(Modifier.heightIn(max = 480.dp).navigationBarsPadding()) {
            item(key = "new") {
                SheetRow(stringResource(R.string.new_album), "new-album-row", onNew) { Icon(Icons.plus, null, tint = Moss.colors.accent) }
            }
            items(albums, key = { it.name + it.shelf }) { album ->
                SheetRow(album.name, "pick-${album.name}", { onPick(album) }) { CoverImage(gallery, album.first, Modifier.size(44.dp)) }
            }
        }
    }
}

@Composable
private fun SheetRow(title: String, tag: String, onClick: () -> Unit, image: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag).padding(Space.lg, Space.md),
        Arrangement.spacedBy(Space.lg),
        Alignment.CenterVertically,
    ) {
        image()
        Text(title, color = Moss.colors.ink, style = Moss.type.bodyLarge)
    }
}

@Composable
fun NameDialog(title: Int, start: String, onSave: (String) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onClose,
        { Button({ onSave(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        Modifier.semantics { testTagsAsResourceId = true },
        { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                name,
                { name = it },
                Modifier.focusRequester(focus).testTag("album-name"),
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(media: Media, actions: Actions, onClose: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    LaunchedEffect(Unit) {
        val permission = Manifest.permission.ACCESS_MEDIA_LOCATION
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) launcher.launch(permission)
    }
    val details by produceState<Details?>(null, media, asked) { value = withContext(Dispatchers.IO) { readDetails(context, media) } }
    ModalBottomSheet(
        onClose,
        Modifier.semantics { testTagsAsResourceId = true },
        rememberModalBottomSheetState(true),
        containerColor = Moss.colors.surface,
    ) {
        Column(Modifier.padding(Space.xl, Space.xs).navigationBarsPadding().testTag("details"), Arrangement.spacedBy(Space.sm)) {
            Text(momentLabel(media.taken), color = Moss.colors.ink, style = Moss.type.titleLarge)
            Text(media.name, color = Moss.colors.ink, style = Moss.type.bodyMedium)
            Text(facts(media), color = Moss.colors.muted, style = Moss.type.bodyMedium)
            val taken = listOfNotNull(details?.camera, details?.settings).joinToString(" · ")
            if (taken.isNotEmpty()) Text(taken, color = Moss.colors.muted, style = Moss.type.bodyMedium)
            details?.place?.let { place ->
                Text("%.5f, %.5f".format(place.latitude, place.longitude), color = Moss.colors.muted, style = Moss.type.bodyMedium)
                if (remember { actions.showsMaps() }) {
                    Button({ actions.showOnMap(place, media.name) }, Modifier.testTag("show-on-map")) { Text(stringResource(R.string.show_on_map)) }
                }
            }
        }
    }
}

private fun facts(media: Media): String = listOfNotNull(
    media.folder.ifEmpty { null },
    if (media.shownWidth > 0) "${media.shownWidth} × ${media.shownHeight}" else null,
    if (media.size > 0) sizeText(media.size) else null,
    if (media.video) durationText(media.duration) else null,
).joinToString(" · ")
