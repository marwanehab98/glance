package com.liveglance.app.engine.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.R
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.util.GlanceLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * Resumable WorkManager worker for downloading large (613 MB – 2.59 GB) LiteRT-LM models
 * into [Context.getNoBackupFilesDir] with foreground execution, HTTP Range resume, and SHA-256 verification.
 */
class LlmModelDownloadWorker@JvmOverloads constructor(
    appContext: Context,
    params: WorkerParameters,
    private val container: AppContainer = LiveGlanceApp.container(appContext)
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val modelId = inputData.getString(KEY_MODEL_ID).orEmpty()
        val spec = LocalLlmCatalog.findPreset(modelId)
        val name = spec?.displayName ?: "AI Model"
        return createForegroundInfo(name, 0L, spec?.expectedSizeBytes ?: 0L)
    }

    override suspend fun doWork(): Result = withContext(container.dispatchers.io) {
        val modelId = inputData.getString(KEY_MODEL_ID) ?: return@withContext Result.failure()
        val spec = LocalLlmCatalog.findPreset(modelId) ?: return@withContext Result.failure()
        // Only swallow the documented foreground-promotion failures (background FGS start
        // restrictions / missing permission); CancellationException always propagates.
        try {
            setForeground(createForegroundInfo(spec.displayName, 0L, spec.expectedSizeBytes))
        } catch (e: IllegalStateException) {
            GlanceLog.w(TAG, "Could not promote model download to foreground", e)
        } catch (e: SecurityException) {
            GlanceLog.w(TAG, "Foreground service permission denied for model download", e)
        }
        var lastNotifUpdateMs = 0L
        try {
            val outcome = LocalLlmModelManager.downloadModelWithOutcome(
                context = applicationContext,
                spec = spec,
                onProgress = { downloaded, total ->
                    val now = System.currentTimeMillis()
                    if (now - lastNotifUpdateMs >= 1_000L) {
                        lastNotifUpdateMs = now
                        try {
                            setForegroundAsync(createForegroundInfo(spec.displayName, downloaded, total))
                        } catch (e: IllegalStateException) {
                            GlanceLog.w(TAG, "Progress notification update failed", e)
                        }
                    }
                }
            )
            when (outcome) {
                DownloadOutcome.SUCCESS -> Result.success()
                DownloadOutcome.RETRYABLE_ERROR -> if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
                DownloadOutcome.PERMANENT_ERROR -> Result.failure()
            }
        } catch (ce: CancellationException) {
            LocalLlmModelManager.onWorkerCancelled()
            throw ce
        }
    }

    private fun createForegroundInfo(
        modelName: String,
        downloadedBytes: Long,
        totalBytes: Long
    ): ForegroundInfo {
        ensureDownloadChannel()
        val percent = if (totalBytes > 0L) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else {
            0
        }
        val subtitle = if (downloadedBytes > 0L && totalBytes > 0L) {
            "${formatBytes(downloadedBytes)} / ${formatBytes(totalBytes)} ($percent%)"
        } else {
            "Preparing download…"
        }
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_glance)
            .setContentTitle("Downloading $modelName")
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, totalBytes <= 0L)
            .build()

        return ForegroundInfo(
            DOWNLOAD_NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    private fun ensureDownloadChannel() {
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AI Model Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progress for offline LiteRT-LM model downloads"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 5
        private const val TAG = "LlmModelDownloadWorker"
        const val WORK_NAME = "liveglance_llm_model_download"
        const val KEY_MODEL_ID = "model_id"
        private const val CHANNEL_ID = "llm_model_download"
        private const val DOWNLOAD_NOTIFICATION_ID = 9901
    }
}
