package com.liveglance.app.engine.sports

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.R
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.LiveUpdateValidator
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.engine.calendar.CalendarEngine
import com.liveglance.app.engine.calendar.ScheduleAlarmReceiver
import java.util.Locale
import kotlinx.coroutines.withContext

class SportsScheduleWorker@JvmOverloads constructor(
    appContext: Context,
    params: WorkerParameters,
    private val container: AppContainer = LiveGlanceApp.container(appContext)
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(container.dispatchers.io) {
        val settings = container.preferencesStore.currentSettings()
        if (!settings.isEnabled(FeatureModule.SPORTS)) return@withContext Result.success()

        val teams = container.db.sportsTeamDao().getAll()
        if (teams.isEmpty()) return@withContext Result.success()

        val baseUrl = inputData.getString(KEY_ESPN_BASE_URL) ?: EspnClient.DEFAULT_BASE_URL
        val publisher = container.publisher
        val hasLiveOrImminent = pollTeamsAndPublish(publisher, teams, baseUrl)

        if (hasLiveOrImminent && inputData.getBoolean(KEY_START_LIVE_SERVICE, true)) {
            // Android 16/17-safe background polling: chain exact alarm ticks instead of background dataSync FGS
            CalendarEngine.scheduleExactAlarm(
                context = applicationContext,
                reqCode = CalendarEngine.REQ_SPORTS_LIVE,
                action = ScheduleAlarmReceiver.ACTION_SYNC_SPORTS_LIVE,
                triggerAtMs = container.clock.millis() + LIVE_POLL_INTERVAL_MS
            )
        } else {
            CalendarEngine.cancelAlarm(
                context = applicationContext,
                reqCode = CalendarEngine.REQ_SPORTS_LIVE,
                action = ScheduleAlarmReceiver.ACTION_SYNC_SPORTS_LIVE
            )
        }

        Result.success()
    }

    companion object {
        /** Keep showing a final score for 4h after kickoff. */
        private const val FINAL_SCORE_WINDOW_MS = 4 * 60 * 60_000L
        const val KEY_ESPN_BASE_URL = "espn_base_url"
        const val KEY_START_LIVE_SERVICE = "start_live_service"
        const val LIVE_POLL_INTERVAL_MS = 60_000L

        /**
         * Polls ESPN scoreboards (using soccer/all/scoreboard + soccer/all/teams/{id} for all-competitions
         * soccer coverage) and publishes promoted ProgressStyle Live Updates with team crests.
         */
        @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
        suspend fun pollTeamsAndPublish(
            publisher: LiveUpdatePublisher,
            teams: List<SportsTeamEntity>,
            baseUrl: String = EspnClient.DEFAULT_BASE_URL
        ): Boolean {
            val nowMs = System.currentTimeMillis()
            var hasLiveOrImminent = false
            val seenEventIds = mutableSetOf<String>()

            // Deduplicate followed teams by (sport, espnTeamId) and group soccer under "all"
            val uniqueTeams = teams.distinctBy { "${it.sport.lowercase(Locale.ROOT)}:${it.espnTeamId}" }
            val byGroup = uniqueTeams.groupBy { team ->
                val sport = team.sport.lowercase(Locale.ROOT)
                sport to EspnClient.normalizedLeagueForStorage(sport, team.league)
            }

            for ((key, groupTeams) in byGroup) {
                val (sport, league) = key
                val board = EspnClient.fetchScoreboard(sport, league, baseUrl = baseUrl)
                for (team in groupTeams) {
                    val match = board?.let { EspnClient.findTeamMatch(it, team.espnTeamId) }
                        ?: if (sport == "soccer") {
                            EspnClient.fetchSoccerTeamNextMatch(team.espnTeamId, baseUrl = baseUrl)
                        } else {
                            null
                        }
                        ?: continue

                    if (!seenEventIds.add(match.eventId)) continue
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
                        match.state == "post" && (nowMs - match.startEpochMs) in 0..FINAL_SCORE_WINDOW_MS -> {
                            publishMatchLiveUpdate(publisher, match)
                        }
                    }
                }
            }
            return hasLiveOrImminent
        }

        suspend fun publishPreGameCountdown(
            publisher: LiveUpdatePublisher,
            match: MatchSnapshot,
            minsUntil: Long
        ) {
            val homeColor = SportsBadgeRenderer.readableSegmentColor(match.homeColorHex, 0xFF2979FF.toInt())
            val awayColor = SportsBadgeRenderer.readableSegmentColor(match.awayColorHex, 0xFFEF5350.toInt())
            val homeCrest = runCatching {
                SportsBadgeRenderer.renderTeamCrest(match.homeLogoUrl, match.homeAbbr, match.homeColorHex, homeColor)
            }.getOrNull()
            val awayCrest = runCatching {
                SportsBadgeRenderer.renderTeamCrest(match.awayLogoUrl, match.awayAbbr, match.awayColorHex, awayColor)
            }.getOrNull()
            val dualBadge = if (homeCrest != null && awayCrest != null) {
                runCatching { SportsBadgeRenderer.compositePreRenderedCrests(homeCrest, awayCrest) }.getOrNull()
            } else {
                runCatching { SportsBadgeRenderer.renderMatchBadge(match) }.getOrNull()
            }
            val sub = match.competitionName.takeIf { it.isNotBlank() }?.take(24) ?: "Kickoff"

            publisher.publish(
                LiveUpdateRequest(
                    module = FeatureModule.SPORTS,
                    notificationId = FeatureModule.SPORTS.notificationIdFor(match.eventId),
                    dedupKey = "sport_pre_${match.eventId}",
                    title = "${match.homeName} vs ${match.awayName}",
                    subText = sub,
                    shortChipText = "${minsUntil}m",
                    whenEpochMs = match.startEpochMs,
                    largeIcon = dualBadge,
                    template = LiveUpdateTemplate.Progress(
                        body = "Starts in $minsUntil min · ${match.homeAbbr} vs ${match.awayAbbr}",
                        progress = 0,
                        segments = listOf(
                            ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, homeColor),
                            ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, awayColor)
                        ),
                        points = listOf(ProgressPointSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFFFFFFFF.toInt())),
                        startIconBitmap = homeCrest,
                        endIconBitmap = awayCrest,
                        trackerIconRes = R.drawable.ic_notif_sports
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
                "$scoreStr FT".take(LiveUpdateValidator.MAX_CHIP_CHARS)
            }
            val homeColor = SportsBadgeRenderer.readableSegmentColor(match.homeColorHex, 0xFF2979FF.toInt())
            val awayColor = SportsBadgeRenderer.readableSegmentColor(match.awayColorHex, 0xFFEF5350.toInt())
            val homeCrest = runCatching {
                SportsBadgeRenderer.renderTeamCrest(match.homeLogoUrl, match.homeAbbr, match.homeColorHex, homeColor)
            }.getOrNull()
            val awayCrest = runCatching {
                SportsBadgeRenderer.renderTeamCrest(match.awayLogoUrl, match.awayAbbr, match.awayColorHex, awayColor)
            }.getOrNull()
            val dualBadge = if (homeCrest != null && awayCrest != null) {
                runCatching { SportsBadgeRenderer.compositePreRenderedCrests(homeCrest, awayCrest) }.getOrNull()
            } else {
                runCatching { SportsBadgeRenderer.renderMatchBadge(match) }.getOrNull()
            }
            val matchProgress = SportsBadgeRenderer.estimateMatchProgress(match.state, match.shortDetail)
            val statusLine = if (match.state == "in") {
                "${match.shortDetail.ifBlank { "Live" }} · ${match.homeAbbr} ${match.homeScore}–${match.awayScore} ${match.awayAbbr}"
            } else {
                "Full Time · ${match.homeAbbr} ${match.homeScore}–${match.awayScore} ${match.awayAbbr}"
            }
            val sub = match.competitionName.takeIf { it.isNotBlank() }?.take(24)
                ?: if (match.state == "in") "Live" else "Final"

            publisher.publish(
                LiveUpdateRequest(
                    module = FeatureModule.SPORTS,
                    notificationId = FeatureModule.SPORTS.notificationIdFor(match.eventId),
                    dedupKey = "sport_${match.eventId}_${match.state}",
                    title = "${match.homeName} ${match.homeScore} – ${match.awayScore} ${match.awayName}",
                    subText = sub,
                    shortChipText = chip,
                    largeIcon = dualBadge,
                    template = LiveUpdateTemplate.Progress(
                        body = statusLine,
                        progress = matchProgress,
                        segments = listOf(
                            ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, homeColor),
                            ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, awayColor)
                        ),
                        points = listOf(ProgressPointSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFFFFFFFF.toInt())),
                        startIconBitmap = homeCrest,
                        endIconBitmap = awayCrest,
                        trackerIconRes = R.drawable.ic_notif_sports
                    )
                ),
                bypassDismissCheck = false
            )
        }
    }
}
