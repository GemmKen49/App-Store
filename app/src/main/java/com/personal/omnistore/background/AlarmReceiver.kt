package com.personal.omnistore.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.personal.omnistore.OmniApp

/** Handles the alarms, and re-creates them after a restart, app update or clock change. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as OmniApp).container
        when (intent.action) {
            ACTION_CHECK -> TaskService.start(context, TaskService.ACTION_CHECK)
            ACTION_RESUME -> TaskService.start(context, TaskService.ACTION_RESUME)
            else -> {
                container.scheduler.ensure()
                // Newer Android forbids starting the service straight from boot, so go through an alarm.
                if (container.queue.keys.value.isNotEmpty()) container.scheduler.resumeLater(AFTER_BOOT_MS)
            }
        }
    }

    companion object {
        const val ACTION_CHECK = "com.personal.omnistore.CHECK"
        const val ACTION_RESUME = "com.personal.omnistore.RESUME"
        private const val AFTER_BOOT_MS = 2 * 60 * 1000L
    }
}
