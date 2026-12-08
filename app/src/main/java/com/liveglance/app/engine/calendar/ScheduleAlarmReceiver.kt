package com.liveglance.app.engine.calendar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.goAsyncWithTimeout
import com.liveglance.app.engine.sports.SportsScheduleWorker
import com.liveglance.app.engine.travel.FlightTrackerEngine

class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val action = intent.action ?: return
        goAsyncWithTimeout(tag = "ScheduleAlarmReceiver") {
            when (action) {
                ACTION_SYNC_CALENDAR, ACTION_SYNC_BEDTIME -> {
                    CalendarEngine.syncAndPublish(appContext)
                }
                ACTION_SYNC_FLIGHT -> {
                    FlightTrackerEngine.evaluateAndPublish(appContext)
                }
                ACTION_SYNC_SPORTS_LIVE -> {
                    val container = LiveGlanceApp.container(appContext)
                    val settings = container.preferencesStore.currentSettings()
                    val teams = container.db.sportsTeamDao().getAll()
                    if (!settings.isEnabled(FeatureModule.SPORTS) || teams.isEmpty()) {
                        CalendarEngine.cancelAlarm(appContext, CalendarEngine.REQ_SPORTS_LIVE, ACTION_SYNC_SPORTS_LIVE)
                        return@goAsyncWithTimeout
                    }
                    val stillLive = SportsScheduleWorker.pollTeamsAndPublish(container.publisher, teams)
                    if (stillLive) {
                        CalendarEngine.scheduleExactAlarm(
                            appContext,
                            CalendarEngine.REQ_SPORTS_LIVE,
                            ACTION_SYNC_SPORTS_LIVE,
                            container.clock.millis() + SportsScheduleWorker.LIVE_POLL_INTERVAL_MS
                        )
                    } else {
                        CalendarEngine.cancelAlarm(appContext, CalendarEngine.REQ_SPORTS_LIVE, ACTION_SYNC_SPORTS_LIVE)
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_SYNC_CALENDAR = "com.liveglance.app.ACTION_SYNC_CALENDAR"
        const val ACTION_SYNC_BEDTIME = "com.liveglance.app.ACTION_SYNC_BEDTIME"
        const val ACTION_SYNC_FLIGHT = "com.liveglance.app.ACTION_SYNC_FLIGHT"
        const val ACTION_SYNC_SPORTS_LIVE = "com.liveglance.app.ACTION_SYNC_SPORTS_LIVE"
    }
}
