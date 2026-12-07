package com.liveglance.app.engine.sports

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.liveglance.app.R
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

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
            stopSelf()
            return START_NOT_STICKY
        }

        if (pollJob?.isActive != true) {
            pollJob = scope.launch {
                val db = AppDatabase.getInstance(applicationContext)
                val publisher = LiveUpdatePublisher(applicationContext, db)
                var idlePolls = 0

                while (isActive) {
                    val settings = PreferencesStore(applicationContext).currentSettings()
                    val teams = db.sportsTeamDao().getAll()
                    if (!settings.isEnabled(FeatureModule.SPORTS) || teams.isEmpty()) break

                    var anyActive = false
                    val nowMs = System.currentTimeMillis()
                    for ((key, leagueTeams) in teams.groupBy { it.sport to it.league }) {
                        val board = EspnClient.fetchScoreboard(key.first, key.second) ?: continue
                        for (team in leagueTeams) {
                            val match = EspnClient.findTeamMatch(board, team.espnTeamId) ?: continue
                            val minsUntil = (match.startEpochMs - nowMs) / 60_000L
                            if (match.state == "in") {
                                anyActive = true
                                SportsScheduleWorker.publishMatchLiveUpdate(publisher, match)
                            } else if (match.state == "pre" && minsUntil in 1..45) {
                                anyActive = true
                                SportsScheduleWorker.publishPreGameCountdown(publisher, match, minsUntil)
                            } else if (match.state == "post") {
                                SportsScheduleWorker.publishMatchLiveUpdate(publisher, match)
                            }
                        }
                    }

                    if (anyActive) {
                        idlePolls = 0
                    } else {
                        idlePolls++
                        if (idlePolls >= 3) break
                    }
                    delay(45_000L)
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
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
        private const val CHANNEL_ID = "liveglance_sports_sync"
        private const val FGS_ID = 1994
    }
}
