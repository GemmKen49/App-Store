package com.personal.omnistore.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.personal.omnistore.OmniApp

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as OmniApp
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val packageName = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmation(intent) ?: return
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { app.container.report("Could not open the install prompt: ${it.message}") }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                val key = intent.getStringExtra(EXTRA_KEY) ?: return
                val marker = intent.getStringExtra(EXTRA_MARKER)
                app.container.tracked.update(key) { it.copy(installedMarker = marker, packageName = packageName) }
                app.container.report("Installed $packageName")
            }
            else -> {
                val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                app.container.report("Install failed for $packageName. $reason")
            }
        }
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
    }
}
