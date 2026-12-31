package io.github.leonardroepcke.files.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import io.github.leonardroepcke.files.R
import java.io.File

data class Volume(val path: String, val label: String, val removable: Boolean, val free: Long, val total: Long)

fun hasFullAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
    else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

fun internalRoot(): String = Environment.getExternalStorageDirectory().path

fun readVolumes(context: Context): List<Volume> {
    val internal = File(internalRoot())
    val main = Volume(internal.path, context.getString(R.string.internal_storage), false, internal.usableSpace, internal.totalSpace)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return listOf(main)
    val others = context.getSystemService(StorageManager::class.java).storageVolumes
        .filter { !it.isPrimary && it.state in setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY) }
        .mapNotNull { volume -> volume.directory?.let { Volume(it.path, volume.getDescription(context), true, it.usableSpace, it.totalSpace) } }
    return listOf(main) + others
}
