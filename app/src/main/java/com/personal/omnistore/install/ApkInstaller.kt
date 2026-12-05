package com.personal.omnistore.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Installs one APK, or a base APK with its splits, through Android's standard installer. */
class ApkInstaller(private val context: Context) {
    /** @param pinned the user picked this particular version. */
    suspend fun install(files: List<File>, packageName: String, key: String, marker: String, pinned: Boolean): Unit =
        withContext(Dispatchers.IO) {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(packageName)
            val sessionId = installer.createSession(params)
            try {
                installer.openSession(sessionId).use { session ->
                    files.forEachIndexed { index, file ->
                        session.openWrite("part$index.apk", 0, file.length()).use { output ->
                            file.inputStream().use { it.copyTo(output) }
                            session.fsync(output)
                        }
                    }
                    val intent = Intent(context, InstallReceiver::class.java)
                        .putExtra(InstallReceiver.EXTRA_KEY, key)
                        .putExtra(InstallReceiver.EXTRA_MARKER, marker)
                        .putExtra(InstallReceiver.EXTRA_PACKAGE, packageName)
                        .putExtra(InstallReceiver.EXTRA_PINNED, pinned)
                    // The system fills in the result extras, so the PendingIntent must be mutable.
                    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                    val pending = PendingIntent.getBroadcast(
                        context,
                        sessionId,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                    )
                    session.commit(pending.intentSender)
                }
            } catch (error: Throwable) {
                runCatching { installer.abandonSession(sessionId) }
                throw error
            }
        }
}
