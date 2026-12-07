package com.liveglance.app

import android.app.Application
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.engine.EngineScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LiveGlanceApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        LiveUpdatePublisher(this).ensureChannels()
        appScope.launch {
            EngineScheduler.syncAllSchedules(this@LiveGlanceApp)
        }
    }
}
