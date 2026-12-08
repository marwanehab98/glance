package com.liveglance.app.core.liveupdate

import com.liveglance.app.core.util.GlanceLog
import android.content.BroadcastReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Safely runs asynchronous work inside a [BroadcastReceiver.onReceive] with a bounded timeout
 * (preventing Android's 10-second receiver ANR) and guarantees scope cancellation and
 * [BroadcastReceiver.PendingResult.finish] invocation.
 */
@Suppress("TooGenericExceptionCaught")
internal fun BroadcastReceiver.goAsyncWithTimeout(
    tag: String,
    timeoutMs: Long = 8_000L,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    block: suspend () -> Unit
) {
    val pendingResult = goAsync() ?: return
    val handler = CoroutineExceptionHandler { _, throwable ->
        GlanceLog.e(tag, "BroadcastReceiver coroutine failed", throwable)
    }
    val scope = CoroutineScope(SupervisorJob() + dispatcher + handler)
    scope.launch {
        try {
            withTimeout(timeoutMs) {
                block()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            GlanceLog.w(tag, "BroadcastReceiver work failed: ${e.message}", e)
        } finally {
            scope.cancel()
            pendingResult.finish()
        }
    }
}
