package io.github.leonardroepcke.moss.link

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

private const val FAMILY = "io.github.leonardroepcke"

fun Intent.mossLink(app: String): MossLink? {
    val isReplayed = flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
    if (action != Intent.ACTION_VIEW || isReplayed) return null
    return parseMossLink(dataString)?.takeIf { it.app == app }
}

fun MossLink.toIntent(readable: Uri? = null): Intent {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(toString()))
        .setPackage("$FAMILY.$app")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (readable == null) return intent
    intent.clipData = ClipData.newRawUri(null, readable)
    return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

fun Context.canOpen(link: MossLink): Boolean = link.toIntent().resolveActivity(packageManager) != null

fun Context.open(link: MossLink, readable: Uri? = null): Boolean = try {
    startActivity(link.toIntent(readable))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
