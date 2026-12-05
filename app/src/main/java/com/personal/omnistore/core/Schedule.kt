package com.personal.omnistore.core

import java.time.Instant
import java.time.ZoneId

/** Timing of the nightly update check. All times are epoch milliseconds. */
object Schedule {
    const val HOUR = 1
    const val RETRY_MS = 60 * 60 * 1000L
    private const val SOON_MS = 60 * 1000L

    private fun dailyAt(now: Long, zone: ZoneId, dayOffset: Long): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .plusDays(dayOffset)
            .atTime(HOUR, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    fun nextDaily(now: Long, zone: ZoneId): Long =
        dailyAt(now, zone, 0).takeIf { it > now } ?: dailyAt(now, zone, 1)

    fun lastDue(now: Long, zone: ZoneId): Long =
        dailyAt(now, zone, 0).takeIf { it <= now } ?: dailyAt(now, zone, -1)

    /** A pending retry wins; a check missed while the phone was off runs soon; otherwise 1 am. */
    fun nextRun(now: Long, zone: ZoneId, lastSuccess: Long, retryAt: Long): Long = when {
        retryAt > now -> retryAt
        lastSuccess < lastDue(now, zone) -> now + SOON_MS
        else -> nextDaily(now, zone)
    }
}
