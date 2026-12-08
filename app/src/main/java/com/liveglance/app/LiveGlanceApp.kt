package com.liveglance.app

import android.app.Application
import android.content.Context
import android.util.Log
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.engine.EngineScheduler
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LiveGlanceApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.publisher.ensureChannels(force = true)
        appScope.launch {
            container.preferencesStore.currentSettings()
            EngineScheduler.syncAllSchedules(this@LiveGlanceApp, allowForegroundServiceStart = false)
        }
    }

    companion object {
        private const val TAG = "LiveGlanceApp"

        val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
            Log.e(TAG, "Uncaught coroutine exception", throwable)
        }

        val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

        fun container(context: Context): AppContainer {
            val app = context.applicationContext
            return if (app is LiveGlanceApp && app::container.isInitialized) {
                app.container
            } else {
                AppContainer(app)
            }
        }
    }
}
