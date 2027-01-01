package io.github.leonardroepcke.gallery.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.core.Library
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.PlaceOnMap
import io.github.leonardroepcke.gallery.core.mapLink
import io.github.leonardroepcke.gallery.data.uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

const val MOST_AT_ONCE = 500

class Actions(
    private val context: Context,
    private val gallery: Gallery,
    private val messages: SnackbarHostState,
    private val scope: CoroutineScope,
    private val ask: (PendingIntent, (Boolean) -> Unit) -> Unit,
) {
    val canTrash: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun trash(media: List<Media>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !fits(media)) return
        val ids = media.mapTo(HashSet()) { it.id }
        ask(MediaStore.createTrashRequest(context.contentResolver, media.map { it.uri }, true)) { done ->
            if (!done) return@ask
            gallery.expectGone(ids)
            gallery.refresh()
            say(context.resources.getQuantityString(R.plurals.deleted, media.size, media.size)) { restore(media) }
        }
    }

    fun restore(media: List<Media>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !fits(media)) return
        ask(MediaStore.createTrashRequest(context.contentResolver, media.map { it.uri }, false)) { done ->
            if (done) gallery.expectBack(media.mapTo(HashSet()) { it.id })
            gallery.refresh()
        }
    }

    fun erase(media: List<Media>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !fits(media)) return
        ask(MediaStore.createDeleteRequest(context.contentResolver, media.map { it.uri })) { gallery.refresh() }
    }

    fun change(message: String?, edit: (Library) -> Library) {
        val before = gallery.library.value
        gallery.change(edit)
        if (message != null) say(message) { gallery.change { before } }
    }

    fun share(media: List<Media>) {
        if (!fits(media)) return
        val uris = ArrayList(media.map { it.uri })
        val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(commonType(media))
        if (uris.size == 1) intent.putExtra(Intent.EXTRA_STREAM, uris[0]) else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.clipData = clipOf(uris)
        start(Intent.createChooser(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    fun openWith(media: Media, action: String) {
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or if (action == Intent.ACTION_EDIT) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        val intent = Intent(action).setDataAndType(media.uri, media.mime).addFlags(access)
        start(Intent.createChooser(intent, null))
    }

    fun showsMaps(): Boolean = Intent(Intent.ACTION_VIEW, "moss://maps/show".toUri()).resolveActivity(context.packageManager) != null

    fun showOnMap(place: PlaceOnMap, label: String) = start(Intent(Intent.ACTION_VIEW, mapLink(place, Uri.encode(label)).toUri()))

    fun openDeleteSetting() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        start(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, "package:${context.packageName}".toUri()))
    }

    fun say(text: String, undo: (() -> Unit)? = null) {
        scope.launch {
            messages.currentSnackbarData?.dismiss()
            val label = if (undo == null) null else context.getString(R.string.undo)
            if (messages.showSnackbar(text, label, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }

    private fun fits(media: List<Media>): Boolean {
        if (media.size > MOST_AT_ONCE) say(context.getString(R.string.too_many, MOST_AT_ONCE))
        return media.size in 1..MOST_AT_ONCE
    }

    private fun start(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { say(context.getString(R.string.no_app)) }
    }
}

fun clipOf(uris: List<Uri>): ClipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }

private fun commonType(media: List<Media>): String {
    val types = media.map { it.mime }.distinct()
    val kinds = types.map { it.substringBefore('/') }.distinct()
    return types.singleOrNull() ?: kinds.singleOrNull()?.let { "$it/*" } ?: "*/*"
}

@Composable
fun rememberActions(gallery: Gallery, messages: SnackbarHostState): Actions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val answer = pending[0]
        pending[0] = null
        if (answer == null) gallery.refresh() else answer(result.resultCode == Activity.RESULT_OK)
    }
    return remember(context, gallery) {
        Actions(context, gallery, messages, scope) { request, answer ->
            pending[0] = answer
            launcher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }
    }
}
