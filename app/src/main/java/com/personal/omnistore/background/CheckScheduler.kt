package com.personal.omnistore.background

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.personal.omnistore.core.Schedule
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScheduleState(val enabled: Boolean, val nextRun: Long, val lastSuccess: Long, val lastResult: String)

/** Sets the alarms for the nightly check and for resuming paused installs. */
class CheckScheduler(private val context: Context) {
    private val prefs = context.getSharedPreferences("schedule", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val mutable = MutableStateFlow(read(0L))
    val state: StateFlow<ScheduleState> = mutable.asStateFlow()

    private val enabled get() = prefs.getBoolean(ENABLED, true)

    private fun read(nextRun: Long) = ScheduleState(
        enabled = prefs.getBoolean(ENABLED, true),
        nextRun = nextRun,
        lastSuccess = if (prefs.getBoolean(CHECKED, false)) prefs.getLong(LAST_SUCCESS, 0) else 0,
        lastResult = prefs.getString(LAST_RESULT, "").orEmpty(),
    )

    val canUseExactAlarms: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    @Synchronized
    fun ensure() {
        val now = System.currentTimeMillis()
        // A new installation waits for the coming night instead of counting as a missed check.
        if (!prefs.contains(LAST_SUCCESS)) prefs.edit().putLong(LAST_SUCCESS, now).apply()
        if (!enabled) {
            alarms.cancel(pending(AlarmReceiver.ACTION_CHECK))
            mutable.value = read(0L)
            return
        }
        val next = Schedule.nextRun(
            now, ZoneId.systemDefault(), prefs.getLong(LAST_SUCCESS, now), prefs.getLong(RETRY_AT, 0),
        )
        set(AlarmReceiver.ACTION_CHECK, next)
        mutable.value = read(next)
    }

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(ENABLED, value).remove(RETRY_AT).apply()
        if (value) prefs.edit().putLong(LAST_SUCCESS, System.currentTimeMillis()).apply()
        ensure()
    }

    /** Books a retry first, so a check that gets killed half way is still repeated. */
    fun checkStarted() {
        prefs.edit().putLong(RETRY_AT, System.currentTimeMillis() + Schedule.RETRY_MS).apply()
        ensure()
    }

    fun checkFinished(success: Boolean, summary: String) {
        val now = System.currentTimeMillis()
        val edit = prefs.edit().putString(LAST_RESULT, summary)
        if (success) {
            edit.putBoolean(CHECKED, true).putLong(LAST_SUCCESS, now).remove(RETRY_AT)
        } else {
            edit.putLong(RETRY_AT, now + Schedule.RETRY_MS)
        }
        edit.apply()
        ensure()
    }

    fun resumeLater(delayMs: Long = Schedule.RETRY_MS) =
        set(AlarmReceiver.ACTION_RESUME, System.currentTimeMillis() + delayMs)

    private fun pending(action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        if (action == AlarmReceiver.ACTION_CHECK) 1 else 2,
        Intent(context, AlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun set(action: String, time: Long) {
        if (canUseExactAlarms) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending(action))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending(action))
        }
    }

    private companion object {
        const val ENABLED = "enabled"
        const val CHECKED = "checked"
        const val LAST_SUCCESS = "lastSuccess"
        const val LAST_RESULT = "lastResult"
        const val RETRY_AT = "retryAt"
    }
}
