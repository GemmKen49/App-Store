package com.personal.omnistore.core

import java.io.IOException

class HttpException(val code: Int, message: String) : IOException(message)

object Retry {
    /** Waits between quick retries of an interrupted download. */
    val DELAYS_SECONDS = listOf(5L, 15L, 30L, 60L, 120L, 300L)

    /** True when trying again later has a real chance of working. */
    fun isTransient(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth++ < 8) {
            when (current) {
                is SecurityException -> return false
                is HttpException -> return current.code in listOf(403, 408, 416, 429) || current.code >= 500
                is IOException -> return true
            }
            current = current.cause
        }
        return false
    }
}
