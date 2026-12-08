package com.liveglance.app.core.util

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException

/**
 * Thin logging facade over [android.util.Log].
 *
 * Pure-JVM unit tests run against the stub `android.jar`, where every framework method throws
 * `RuntimeException("Method ... not mocked.")`. Instead of masking that globally with
 * `isReturnDefaultValues = true`, logging falls back to stderr so production code paths that log
 * stay testable while any other accidental framework call still fails loudly.
 */
object GlanceLog {

    fun d(tag: String, message: String, throwable: Throwable? = null) =
        log(Log.DEBUG, tag, message, throwable)

    fun w(tag: String, message: String, throwable: Throwable? = null) =
        log(Log.WARN, tag, message, throwable)

    fun e(tag: String, message: String, throwable: Throwable? = null) =
        log(Log.ERROR, tag, message, throwable)

    private fun log(priority: Int, tag: String, message: String, throwable: Throwable?) {
        try {
            when (priority) {
                Log.DEBUG -> Log.d(tag, message, throwable)
                Log.WARN -> Log.w(tag, message, throwable)
                else -> Log.e(tag, message, throwable)
            }
        } catch (_: RuntimeException) {
            jvmFallback(priority, tag, message, throwable)
        }
    }

    private fun jvmFallback(priority: Int, tag: String, message: String, throwable: Throwable?) {
        val level = when (priority) {
            Log.DEBUG -> "D"
            Log.WARN -> "W"
            else -> "E"
        }
        System.err.println("$level/$tag: $message")
        throwable?.printStackTrace(System.err)
    }
}

/**
 * Logs a failed [runCatching] at WARN level instead of silently discarding it, while always
 * rethrowing [CancellationException] so structured-concurrency cancellation is never swallowed.
 */
fun <T> Result<T>.logOnFailure(tag: String, message: String): Result<T> = onFailure { error ->
    if (error is CancellationException) throw error
    GlanceLog.w(tag, message, error)
}
