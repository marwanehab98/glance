package com.liveglance.app.engine.sports

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.R
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.util.GlanceLog
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Short-lived foreground service that polls ESPN every 45s ONLY while
 * a user-followed team has an active/imminent match, then stops itself automatically.
 */
class LiveMatchService : Service() {

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        GlanceLog.e(TAG, "Uncaught LiveMatchService coroutine exception", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private var pollJob: Job? = null

    @Suppress("LoopWithTooManyJumpStatements")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sports)
            .setContentTitle("Tracking live match")
            .setContentText("Refreshing scores automatically")
            .setOngoing(true)
            .build()

        runCatching {
            startForeground(FGS_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }.onFailure {
            GlanceLog.w(TAG, "startForeground failed; stopping LiveMatchService", it)
            stopSelf()
            return START_NOT_STICKY
        }

        if (pollJob?.isActive != true) {
            pollJob = scope.launch {
                val container = LiveGlanceApp.container(applicationContext)
                val db = container.db
                val publisher = container.publisher
                var idlePolls = 0

                while (isActive) {
                    val settings = container.preferencesStore.currentSettings()
                    val teams = db.sportsTeamDao().getAll()
                    if (!settings.isEnabled(FeatureModule.SPORTS) || teams.isEmpty()) break

                    val anyActive = SportsScheduleWorker.pollTeamsAndPublish(publisher, teams)

                    if (anyActive) {
                        idlePolls = 0
                    } else {
                        idlePolls++
                        if (idlePolls >= MAX_IDLE_POLLS) break
                    }
                    delay(POLL_INTERVAL_MS)
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        GlanceLog.w(TAG, "LiveMatchService FGS timeout reached (type=$fgsType); stopping cleanly")
        stopSelf(startId)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Live Match Sync", NotificationManager.IMPORTANCE_MIN)
        )
    }

    companion object {
        private const val MAX_IDLE_POLLS = 3
        private const val POLL_INTERVAL_MS = 45_000L
        private const val TAG = "LiveMatchService"
        private const val CHANNEL_ID = "liveglance_sports_sync"
        private const val FGS_ID = 1994
    }
}
