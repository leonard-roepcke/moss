package io.github.leonardroepcke.files.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.ANY_TYPE
import io.github.leonardroepcke.files.core.APP_TYPE
import io.github.leonardroepcke.files.core.commonType
import io.github.leonardroepcke.files.core.extensionOf
import io.github.leonardroepcke.files.core.isEditable
import io.github.leonardroepcke.files.core.preferredApp
import io.github.leonardroepcke.files.core.typeOf
import io.github.leonardroepcke.files.disk.Incoming
import java.io.File
import java.io.FileNotFoundException

fun authority(context: Context) = "${context.packageName}.files"

private fun uriOf(context: Context, path: String): Uri = FileProvider.getUriForFile(context, authority(context), File(path))

private fun mimeOf(name: String): String =
    typeOf(name) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extensionOf(name)) ?: ANY_TYPE

fun openFile(context: Context, path: String): Int? = openUri(context, uriOf(context, path), File(path).name)

fun openUri(context: Context, uri: Uri, name: String): Int? {
    val type = mimeOf(name)
    if (type == APP_TYPE) return R.string.app_file
    val write = if (isEditable(name)) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or write)
    val preferred = preferredApp(name)
    if (preferred != null && start(context, Intent(intent).setPackage(preferred))) return null
    return if (start(context, intent)) null else R.string.no_app
}

private fun start(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

fun shareFiles(context: Context, paths: List<String>) {
    val uris = paths.map { uriOf(context, it) }
    val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    val clip = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    intent.setType(if (paths.size == 1) mimeOf(File(paths.single()).name) else commonType(paths.map { File(it).name }))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .clipData = clip
    context.startActivity(Intent.createChooser(intent, null))
}

fun incomingFrom(context: Context, intent: Intent): List<Incoming> {
    val uris = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }
    val resolver = context.contentResolver
    return uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority != authority(context) }.map { uri ->
        Incoming(nameFor(resolver, uri)) { resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString()) }
    }
}

private fun nameFor(resolver: ContentResolver, uri: Uri): String {
    val known = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: SecurityException) {
        null
    }
    if (!known.isNullOrBlank()) return known
    val ending = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri))
    return if (ending == null) "file" else "file.$ending"
}
