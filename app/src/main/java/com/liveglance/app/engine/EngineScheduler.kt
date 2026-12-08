package com.liveglance.app.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.liveupdate.goAsyncWithTimeout
import com.liveglance.app.engine.calendar.CalendarEngine
import com.liveglance.app.engine.calendar.ScheduleAlarmReceiver
import com.liveglance.app.engine.device.DeviceMonitorService
import com.liveglance.app.engine.finance.FinanceWorker
import com.liveglance.app.engine.sports.SportsScheduleWorker
import com.liveglance.app.engine.weather.WeatherWorker
import com.liveglance.app.core.util.logOnFailure
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

object EngineScheduler {
    private const val TAG = "EngineScheduler"
    private const val WORK_WEATHER = "liveglance_weather_periodic"
    private const val WORK_SPORTS = "liveglance_sports_periodic"
    private const val WORK_FINANCE = "liveglance_finance_periodic"

    private val networkConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    suspend fun syncAllSchedules(
        context: Context,
        allowForegroundServiceStart: Boolean = false,
        container: AppContainer = LiveGlanceApp.container(context)
    ) {
        val appContext = container.appContext
        val settings = container.preferencesStore.currentSettings()
        val wm = runCatching { WorkManager.getInstance(appContext) }
            .logOnFailure(TAG, "WorkManager unavailable; skipping periodic scheduling")
            .getOrNull()
        val publisher = container.publisher
        publisher.ensureChannels()

        // Environment: #1 Weather, #6 AQI, #7 Severe Alerts
        val envEnabled = settings.isEnabled(FeatureModule.WEATHER) ||
            settings.isEnabled(FeatureModule.AIR_QUALITY) ||
            settings.isEnabled(FeatureModule.SEVERE_ALERTS)
        if (envEnabled) {
            val req = PeriodicWorkRequestBuilder<WeatherWorker>(20, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .build()
            wm?.enqueueUniquePeriodicWork(WORK_WEATHER, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm?.cancelUniqueWork(WORK_WEATHER)
            publisher.cancelModule(FeatureModule.WEATHER)
            publisher.cancelModule(FeatureModule.AIR_QUALITY)
            publisher.cancelModule(FeatureModule.SEVERE_ALERTS)
        }

        // #4 Sports
        if (settings.isEnabled(FeatureModule.SPORTS)) {
            val req = PeriodicWorkRequestBuilder<SportsScheduleWorker>(30, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .build()
            wm?.enqueueUniquePeriodicWork(WORK_SPORTS, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm?.cancelUniqueWork(WORK_SPORTS)
            CalendarEngine.cancelAlarm(appContext, CalendarEngine.REQ_SPORTS_LIVE, ScheduleAlarmReceiver.ACTION_SYNC_SPORTS_LIVE)
            publisher.cancelModule(FeatureModule.SPORTS)
        }

        // #5 Finance
        if (settings.isEnabled(FeatureModule.FINANCE)) {
            val req = PeriodicWorkRequestBuilder<FinanceWorker>(30, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .build()
            wm?.enqueueUniquePeriodicWork(WORK_FINANCE, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm?.cancelUniqueWork(WORK_FINANCE)
            publisher.cancelModule(FeatureModule.FINANCE)
        }

        // #9 Upcoming, #16 Travel, #17 Bedtime
        if (settings.isEnabled(FeatureModule.UPCOMING) ||
            settings.isEnabled(FeatureModule.TRAVEL) ||
            settings.isEnabled(FeatureModule.BEDTIME)
        ) {
            CalendarEngine.syncAndPublish(appContext)
        } else {
            CalendarEngine.cancelAlarm(appContext, CalendarEngine.REQ_CALENDAR, ScheduleAlarmReceiver.ACTION_SYNC_CALENDAR)
            CalendarEngine.cancelAlarm(appContext, CalendarEngine.REQ_BEDTIME, ScheduleAlarmReceiver.ACTION_SYNC_BEDTIME)
            CalendarEngine.cancelAlarm(appContext, CalendarEngine.REQ_FLIGHT, ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT)
            publisher.cancelModule(FeatureModule.UPCOMING)
            publisher.cancelModule(FeatureModule.TRAVEL)
            publisher.cancelModule(FeatureModule.BEDTIME)
        }

        // #21 Connected devices & #24 Flashlight
        DeviceMonitorService.syncState(appContext, allowForegroundStart = allowForegroundServiceStart)
    }

    fun triggerImmediateRefresh(context: Context) {
        val appContext = context.applicationContext
        val wm = WorkManager.getInstance(appContext)
        wm.enqueue(OneTimeWorkRequestBuilder<WeatherWorker>().setConstraints(networkConstraints).build())
        wm.enqueue(OneTimeWorkRequestBuilder<SportsScheduleWorker>().setConstraints(networkConstraints).build())
        wm.enqueue(OneTimeWorkRequestBuilder<FinanceWorker>().setConstraints(networkConstraints).build())
        LiveGlanceApp.appScope.launch {
            CalendarEngine.syncAndPublish(appContext)
        }
    }
}

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val appContext = context.applicationContext
        goAsyncWithTimeout(tag = "BootRescheduleReceiver") {
            EngineScheduler.syncAllSchedules(appContext)
        }
    }
}
