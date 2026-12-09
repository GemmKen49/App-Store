package com.personal.omnistore.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.personal.omnistore.R
import com.personal.omnistore.ui.MainActivity

class Notifications(private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    init {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(PROGRESS, "Downloads and checks", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(UPDATES, "Available updates", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(ACTION, "Install confirmations and results", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    private fun builder(channel: String, title: String, text: String) =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))

    private fun openApps(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_APPS, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun progress(text: String): Notification = builder(PROGRESS, "OmniStore", text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openApps())
        .build()

    fun showProgress(text: String) = manager.notify(PROGRESS_ID, progress(text))

    /**
     * @param signature identifies this set of updates, so hourly retries do not repeat the same alert.
     * @param complete whether every app could be checked.
     */
    fun updates(names: List<String>, signature: String, complete: Boolean, problems: List<String>) {
        if (names.isEmpty() && problems.isEmpty()) {
            if (complete) manager.cancel(UPDATES_ID)
            return
        }
        if (!complete && signature == prefs.getString(SIGNATURE, null)) return
        prefs.edit().putString(SIGNATURE, signature).apply()
        val title = when (names.size) {
            0 -> "Update check problem"
            1 -> "1 update available"
            else -> "${names.size} updates available"
        }
        val text = (names + problems).joinToString("\n")
        manager.notify(
            UPDATES_ID,
            builder(UPDATES, title, text).setContentIntent(openApps()).setAutoCancel(true).apply {
                if (names.isNotEmpty()) addAction(0, "Update all", updateAll())
            }.build(),
        )
    }

    fun clearUpdates() = manager.cancel(UPDATES_ID)

    private fun updateAll(): PendingIntent = PendingIntent.getForegroundService(
        context,
        UPDATE_ALL_REQUEST,
        Intent(context, TaskService::class.java).setAction(TaskService.ACTION_UPDATE_ALL),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun confirmInstall(key: String, packageName: String, confirm: Intent) {
        val pending = PendingIntent.getActivity(
            context,
            key.hashCode(),
            confirm,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            key,
            CONFIRM_ID,
            builder(ACTION, "Tap to confirm install", packageName).setContentIntent(pending).setAutoCancel(true).build(),
        )
    }

    fun clearConfirm(key: String) = manager.cancel(key, CONFIRM_ID)

    fun installResult(key: String, text: String) = manager.notify(
        key,
        RESULT_ID,
        builder(ACTION, "OmniStore", text).setContentIntent(openApps()).setAutoCancel(true).build(),
    )

    companion object {
        const val PROGRESS_ID = 1
        private const val UPDATES_ID = 2
        private const val UPDATE_ALL_REQUEST = 3
        private const val CONFIRM_ID = 3
        private const val RESULT_ID = 4
        private const val PROGRESS = "progress"
        private const val UPDATES = "updates"
        private const val ACTION = "action"
        private const val SIGNATURE = "signature"
    }
}
