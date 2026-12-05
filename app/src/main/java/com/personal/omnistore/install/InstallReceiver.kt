package com.personal.omnistore.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.personal.omnistore.OmniApp

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as OmniApp).container
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val packageName = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = confirmation(intent)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
            // Android silently blocks this from the background, so a notification is posted as well.
            container.notifications.confirmInstall(key, packageName, confirm)
            runCatching { context.startActivity(confirm) }
            return
        }
        container.notifications.clearConfirm(key)
        val success = status == PackageInstaller.STATUS_SUCCESS
        if (success) {
            val marker = intent.getStringExtra(EXTRA_MARKER)
            val pinned = intent.getBooleanExtra(EXTRA_PINNED, false)
            container.tracked.update(key) {
                // Choosing an older version also skips the newer one, so it is not offered straight back.
                val ignored = if (pinned && marker != it.latestMarker) it.latestMarker else it.ignoredMarker
                it.copy(installedMarker = marker, packageName = packageName, ignoredMarker = ignored)
            }
            container.deleteDownloads(key)
            container.report("Installed $packageName")
            container.notifications.installResult(key, "Installed $packageName")
        } else {
            val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
            // A cancelled prompt keeps the files, so trying again needs no new download.
            if (status != PackageInstaller.STATUS_FAILURE_ABORTED) container.deleteDownloads(key)
            container.report("Install failed for $packageName. $reason")
            container.notifications.installResult(key, "Install failed for $packageName. $reason")
        }
        container.installResults.remove(key)?.complete(success)
    }

    @Suppress("DEPRECATION")
    private fun confirmation(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    companion object {
        const val EXTRA_KEY = "omnistore.key"
        const val EXTRA_MARKER = "omnistore.marker"
        const val EXTRA_PACKAGE = "omnistore.package"
        const val EXTRA_PINNED = "omnistore.pinned"
    }
}
