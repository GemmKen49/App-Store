package com.personal.omnistore.core

object GitHubLimits {
    private const val DEFAULT_WAIT_MS = 60_000L

    /** When the reply is a rate limit, returns the time to try again (epoch millis), otherwise null. */
    fun retryAt(
        code: Int,
        retryAfterSeconds: String?,
        remaining: String?,
        resetEpochSeconds: String?,
        body: String,
        now: Long,
    ): Long? {
        if (code != 403 && code != 429) return null
        retryAfterSeconds?.toLongOrNull()?.let { return now + it * 1000 }
        if (remaining == "0") {
            return resetEpochSeconds?.toLongOrNull()?.let { it * 1000 } ?: (now + DEFAULT_WAIT_MS)
        }
        return if (code == 429 || body.contains("rate limit", ignoreCase = true)) now + DEFAULT_WAIT_MS else null
    }
}
