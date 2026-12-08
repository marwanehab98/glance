package com.liveglance.app

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.util.GlanceLog
import com.liveglance.app.engine.EngineScheduler
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LiveGlanceApp : Application(), Configuration.Provider {

    lateinit var container: AppContainer
        private set

    /** Initial schedule reconciliation launched from [onCreate]; tests join it to avoid racing it. */
    internal var startupSync: Job? = null
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(container(this).workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.publisher.ensureChannels(force = true)
        startupSync = appScope.launch {
            container.preferencesStore.currentSettings()
            EngineScheduler.syncAllSchedules(this@LiveGlanceApp, allowForegroundServiceStart = false)
        }
    }

    companion object {
        private const val TAG = "LiveGlanceApp"

        val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
            GlanceLog.e(TAG, "Uncaught coroutine exception", throwable)
        }

        val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

        @Volatile
        private var fallbackContainer: AppContainer? = null

        /**
         * Returns the process-wide [AppContainer]. Under test harnesses whose Application is not
         * [LiveGlanceApp] (or before `onCreate`), a single fallback container is cached per process
         * so background components never construct duplicate DataStore/Room/publisher graphs.
         */
        fun container(context: Context): AppContainer {
            val app = context.applicationContext
            if (app is LiveGlanceApp && app::container.isInitialized) return app.container
            return fallbackContainer ?: synchronized(this) {
                fallbackContainer ?: AppContainer(app).also { fallbackContainer = it }
            }
        }

        internal fun resetForTests() {
            fallbackContainer = null
        }
    }
}
