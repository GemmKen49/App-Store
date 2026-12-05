package com.personal.omnistore.core

import java.util.Locale

/** Download speed over the last few seconds, and the time left at that speed. */
class SpeedMeter {
    data class Sample(val done: Long, val total: Long, val bytesPerSecond: Long?, val secondsLeft: Long?) {
        val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null

        fun describe(): String = buildList {
            fraction?.let { add("${(it * 100).toInt()}%") }
            add(if (total > 0) "${size(done)} of ${size(total)}" else size(done))
            bytesPerSecond?.let { add("${size(it)}/s") }
            secondsLeft?.let { add("${duration(it)} left") }
        }.joinToString(" · ")
    }

    private val window = ArrayDeque<Pair<Long, Long>>()
    private var lastReport: Long? = null

    /** Returns null when it is too soon to refresh the display. */
    fun update(done: Long, total: Long, now: Long): Sample? {
        if (window.isNotEmpty() && done < window.last().second) {
            window.clear()
            lastReport = null
        }
        window.addLast(now to done)
        while (window.size > 2 && now - window.first().first > WINDOW_MS) window.removeFirst()
        val previous = lastReport
        if (previous != null && now - previous < REPORT_MS && done != total) return null
        lastReport = now
        val (since, bytes) = window.first()
        val elapsed = now - since
        val speed = if (elapsed >= REPORT_MS) (done - bytes) * 1000 / elapsed else null
        val left = if (speed != null && speed > 0 && total > done) (total - done + speed - 1) / speed else null
        return Sample(done, total, speed, left)
    }

    companion object {
        private const val WINDOW_MS = 4000L
        private const val REPORT_MS = 500L

        fun size(bytes: Long): String = when {
            bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
            bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
            bytes >= 1L shl 10 -> "${bytes shr 10} KB"
            else -> "$bytes B"
        }

        fun duration(seconds: Long): String = when {
            seconds >= 3600 -> "${seconds / 3600}h ${seconds % 3600 / 60}m"
            seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
            else -> "${seconds}s"
        }
    }
}
