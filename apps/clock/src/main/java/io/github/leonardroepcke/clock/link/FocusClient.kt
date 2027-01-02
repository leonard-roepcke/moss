package io.github.leonardroepcke.clock.link

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import io.github.leonardroepcke.clock.R

private const val AUTHORITY = "io.github.leonardroepcke.fallow.commands"
private const val PERMISSION = "io.github.leonardroepcke.fallow.permission.COMMANDS"

fun canStartFocus(context: Context): Boolean =
    context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED &&
        context.packageManager.resolveContentProvider(AUTHORITY, 0) != null

fun startFocus(context: Context, minutes: Long): String {
    val lines = try {
        context.contentResolver.call(Uri.parse("content://$AUTHORITY"), "run", "focus ${minutes}m", null)?.getStringArray("lines")
    } catch (_: RuntimeException) {
        null
    }
    return lines?.joinToString(" ")?.ifBlank { null } ?: context.getString(R.string.focus_failed)
}
