package com.personal.omnistore.core

object Errors {
    /** The error type, its message and where it was thrown, short enough to screenshot. */
    fun detail(error: Throwable, frames: Int = 4): String {
        val message = error.message?.let { ": $it" }.orEmpty()
        val trace = error.stackTrace.take(frames).joinToString("") {
            "\nat ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
        }
        return error.javaClass.simpleName + message + trace
    }
}
