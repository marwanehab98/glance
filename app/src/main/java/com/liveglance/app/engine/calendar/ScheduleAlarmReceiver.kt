package com.liveglance.app.engine.calendar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.liveglance.app.engine.travel.FlightTrackerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_SYNC_CALENDAR, ACTION_SYNC_BEDTIME -> {
                        CalendarEngine.syncAndPublish(context.applicationContext)
                    }
                    ACTION_SYNC_FLIGHT -> {
                        FlightTrackerEngine.evaluateAndPublish(context.applicationContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SYNC_CALENDAR = "com.liveglance.app.ACTION_SYNC_CALENDAR"
        const val ACTION_SYNC_BEDTIME = "com.liveglance.app.ACTION_SYNC_BEDTIME"
        const val ACTION_SYNC_FLIGHT = "com.liveglance.app.ACTION_SYNC_FLIGHT"
    }
}
