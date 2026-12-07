package com.liveglance.app.engine.sports

import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SportsScheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = PreferencesStore(applicationContext).currentSettings()
        if (!settings.isEnabled(FeatureModule.SPORTS)) return@withContext Result.success()

        val db = AppDatabase.getInstance(applicationContext)
        val teams = db.sportsTeamDao().getAll()
        if (teams.isEmpty()) return@withContext Result.success()

        val baseUrl = inputData.getString(KEY_ESPN_BASE_URL) ?: EspnClient.DEFAULT_BASE_URL
        val publisher = LiveUpdatePublisher(applicationContext, db)
        val nowMs = System.currentTimeMillis()
        var hasLiveOrImminent = false

        val byLeague = teams.groupBy { it.sport to it.league }
        for ((key, leagueTeams) in byLeague) {
            val board = EspnClient.fetchScoreboard(key.first, key.second, baseUrl = baseUrl) ?: continue
            for (team in leagueTeams) {
                val match = EspnClient.findTeamMatch(board, team.espnTeamId) ?: continue
                val minsUntil = (match.startEpochMs - nowMs) / 60_000L

                when {
                    match.state == "in" -> {
                        hasLiveOrImminent = true
                        publishMatchLiveUpdate(publisher, match)
                    }
                    match.state == "pre" && minsUntil in 1..45 -> {
                        hasLiveOrImminent = true
                        publishPreGameCountdown(publisher, match, minsUntil)
                    }
                    match.state == "post" && (nowMs - match.startEpochMs) in 0..(4 * 60 * 60_000L) -> {
                        publishMatchLiveUpdate(publisher, match)
                    }
                }
            }
        }

        if (hasLiveOrImminent && inputData.getBoolean(KEY_START_LIVE_SERVICE, true)) {
            runCatching {
                applicationContext.startForegroundService(
                    Intent(applicationContext, LiveMatchService::class.java)
                )
            }
        }

        Result.success()
    }

    companion object {
        const val KEY_ESPN_BASE_URL = "espn_base_url"
        const val KEY_START_LIVE_SERVICE = "start_live_service"

        suspend fun publishPreGameCountdown(
            publisher: LiveUpdatePublisher,
            match: MatchSnapshot,
            minsUntil: Long
        ) {
            publisher.publish(
                LiveUpdateRequest(
                    module = FeatureModule.SPORTS,
                    notificationId = FeatureModule.SPORTS.baseNotificationId + (match.eventId.hashCode() and 0x1F),
                    dedupKey = "sport_pre_${match.eventId}",
                    title = "${match.homeName} vs ${match.awayName}",
                    subText = "Kickoff soon",
                    shortChipText = "${minsUntil}m",
                    whenEpochMs = match.startEpochMs,
                    template = LiveUpdateTemplate.Metric(
                        metrics = listOf(
                            LiveMetricItem("Starts", LiveMetricValue.CountdownVal(match.startEpochMs)),
                            LiveMetricItem("Match", LiveMetricValue.TextVal("${match.homeAbbr}-${match.awayAbbr}"))
                        ),
                        criticalIndex = 0
                    )
                )
            )
        }

        suspend fun publishMatchLiveUpdate(
            publisher: LiveUpdatePublisher,
            match: MatchSnapshot
        ) {
            val scoreStr = "${match.homeScore}-${match.awayScore}"
            val clockShort = match.shortDetail.replace(" ", "").take(4)
            val chip = if (match.state == "in") {
                if ("$scoreStr $clockShort".length <= 7) "$scoreStr $clockShort" else scoreStr
            } else {
                "$scoreStr FT".take(7)
            }

            publisher.publish(
                LiveUpdateRequest(
                    module = FeatureModule.SPORTS,
                    notificationId = FeatureModule.SPORTS.baseNotificationId + (match.eventId.hashCode() and 0x1F),
                    dedupKey = "sport_${match.eventId}_${match.state}",
                    title = "${match.homeName} vs ${match.awayName}",
                    subText = if (match.state == "in") "Live" else "Final",
                    shortChipText = chip,
                    template = LiveUpdateTemplate.Metric(
                        metrics = listOf(
                            LiveMetricItem(match.homeAbbr.take(10), LiveMetricValue.TextVal(match.homeScore)),
                            LiveMetricItem("Time", LiveMetricValue.TextVal(match.shortDetail.ifBlank { "LIVE" }.take(8))),
                            LiveMetricItem(match.awayAbbr.take(10), LiveMetricValue.TextVal(match.awayScore))
                        ),
                        criticalIndex = 0
                    )
                ),
                bypassDismissCheck = match.state == "in"
            )
        }
    }
}
