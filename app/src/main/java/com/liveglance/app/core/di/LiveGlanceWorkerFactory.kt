package com.liveglance.app.core.di

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.liveglance.app.engine.ai.LlmModelDownloadWorker
import com.liveglance.app.engine.finance.FinanceWorker
import com.liveglance.app.engine.sports.SportsScheduleWorker
import com.liveglance.app.engine.weather.WeatherWorker

/**
 * Injects the shared [AppContainer] into every LiveGlance worker. Returning `null` for unknown
 * class names lets WorkManager fall back to its default reflective factory (e.g. for
 * androidx-internal workers).
 */
class LiveGlanceWorkerFactory(private val container: AppContainer) : WorkerFactory() {

    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters
    ): ListenableWorker? = when (workerClassName) {
        WeatherWorker::class.java.name -> WeatherWorker(appContext, workerParameters, container)
        FinanceWorker::class.java.name -> FinanceWorker(appContext, workerParameters, container)
        SportsScheduleWorker::class.java.name -> SportsScheduleWorker(appContext, workerParameters, container)
        LlmModelDownloadWorker::class.java.name -> LlmModelDownloadWorker(appContext, workerParameters, container)
        else -> null
    }
}
