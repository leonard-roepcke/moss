package io.github.leonardroepcke.store.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import io.github.leonardroepcke.moss.net.Http
import io.github.leonardroepcke.store.core.Entry
import io.github.leonardroepcke.store.core.Listing
import io.github.leonardroepcke.store.core.Work
import io.github.leonardroepcke.store.data.StoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

const val EXTRA_PACKAGE = "package"

class Installer(private val context: Context, private val repository: StoreRepository) {

    suspend fun install(entry: Entry) = withContext(Dispatchers.IO) {
        val release = entry.release ?: return@withContext
        val name = entry.listing.packageName
        val apk = File(context.cacheDir, "$name.apk")
        repository.setWork(name, Work.Loading(0f))
        try {
            Http.download(release.apkUrl, apk) { repository.setWork(name, Work.Loading(it)) }
            verify(apk, entry.listing, release.sha256)
            repository.setWork(name, Work.Installing)
            commit(apk, name)
        } catch (error: IOException) {
            Log.w("Store", "Could not install $name", error)
            repository.setWork(name, Work.Failed(error.message ?: "Download failed"))
        } finally {
            apk.delete()
        }
    }

    private fun verify(apk: File, listing: Listing, sha256: String?) {
        val info = context.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        val signers = info?.signingInfo?.apkContentsSigners.orEmpty().map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
        val problem = when {
            sha256 != null && sha256Of(apk) != sha256 -> "The download is damaged"
            info?.packageName != listing.packageName -> "The download is a different app"
            signers != listOf(listing.signer) -> "The signature is not yours"
            else -> return
        }
        throw IOException(problem)
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.forEachBlock { bytes, count -> digest.update(bytes, 0, count) }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private fun commit(apk: File, name: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app", 0, apk.length()).use { sink ->
                apk.inputStream().use { it.copyTo(sink) }
                session.fsync(sink)
            }
            session.commit(resultIntent(id, name).intentSender)
        }
    }

    private fun resultIntent(id: Int, name: String): PendingIntent {
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(context, InstallReceiver::class.java).putExtra(EXTRA_PACKAGE, name)
        return PendingIntent.getBroadcast(context, id, intent, mutable or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
