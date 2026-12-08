package com.liveglance.app.engine.travel

import android.content.Context
import android.text.format.DateFormat
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.LiveUpdateValidator
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.engine.calendar.CalendarEngine
import com.liveglance.app.engine.calendar.ScheduleAlarmReceiver
import java.util.Date

object FlightTrackerEngine {
    private const val REQ_FLIGHT_SYNC = 9016
    private const val RESYNC_INTERVAL_MS = 10 * 60_000L
    private const val DEPARTURE_SLACK_MS = 5_000L
    private const val ARRIVAL_SLACK_MS = 2_000L

    private const val PRE_BOARDING_WINDOW_MS = 4 * 60 * 60 * 1000L

    @Suppress("LongMethod")
    suspend fun evaluateAndPublish(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        container: AppContainer = LiveGlanceApp.container(context)
    ) {
        val prefs = container.preferencesStore.currentSettings()
        if (!prefs.isEnabled(FeatureModule.TRAVEL)) return

        val db = container.db
        val publisher = container.publisher
        val flights = db.trackedFlightDao().getUpcomingOrActive(nowMs)

        val activeFlight = flights.firstOrNull { nowMs in it.departureEpochMs..it.arrivalEpochMs }
        val boardingFlight = flights.firstOrNull {
            it.departureEpochMs > nowMs && (it.departureEpochMs - nowMs) <= PRE_BOARDING_WINDOW_MS
        }

        when {
            activeFlight != null -> {
                val total = (activeFlight.arrivalEpochMs - activeFlight.departureEpochMs).coerceAtLeast(60_000L)
                val elapsed = (nowMs - activeFlight.departureEpochMs).coerceIn(0L, total)
                val pct = ((elapsed * 100L) / total).toInt().coerceIn(5, 98)
                val remMin = ((activeFlight.arrivalEpochMs - nowMs) / 60_000L).coerceAtLeast(1)
                val remText = if (remMin >= 60) "${remMin / 60}h ${remMin % 60}m" else "${remMin}m"

                publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.TRAVEL,
                        dedupKey = "flight_live_${activeFlight.flightNumber}_${activeFlight.departureEpochMs}",
                        title = "${activeFlight.flightNumber} · ${activeFlight.origin} → ${activeFlight.destination}",
                        shortChipText = if (remMin >= 60) "${remMin / 60}h${remMin % 60}m".take(LiveUpdateValidator.MAX_CHIP_CHARS) else "${remMin}m",
                        whenEpochMs = activeFlight.arrivalEpochMs,
                        usesChronometer = true,
                        chronometerCountDown = true,
                        template = LiveUpdateTemplate.Progress(
                            body = "In flight · $remText remaining · Arrives ${formatTime(context, activeFlight.arrivalEpochMs)}",
                            progress = pct,
                            segments = listOf(
                                ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFF1A73E8.toInt()),
                                ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFF00BFA5.toInt())
                            ),
                            points = listOf(ProgressPointSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFF4C5CEB.toInt()))
                        )
                    )
                )
                CalendarEngine.scheduleExactAlarm(
                    context,
                    REQ_FLIGHT_SYNC,
                    ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT,
                    (nowMs + RESYNC_INTERVAL_MS).coerceAtMost(activeFlight.arrivalEpochMs + ARRIVAL_SLACK_MS)
                )
            }

            boardingFlight != null -> {
                val minsToDep = ((boardingFlight.departureEpochMs - nowMs) / 60_000L).coerceAtLeast(1)
                val chip = if (minsToDep >= 60) "${minsToDep / 60}h${minsToDep % 60}m".take(LiveUpdateValidator.MAX_CHIP_CHARS) else "${minsToDep}m"
                val metrics = buildList {
                    add(LiveMetricItem("Departs", LiveMetricValue.CountdownVal(boardingFlight.departureEpochMs)))
                    if (boardingFlight.gate.isNotBlank()) {
                        add(LiveMetricItem("Gate", LiveMetricValue.TextVal(boardingFlight.gate)))
                    } else if (boardingFlight.terminal.isNotBlank()) {
                        add(LiveMetricItem("Term", LiveMetricValue.TextVal(boardingFlight.terminal)))
                    } else {
                        add(LiveMetricItem("Time", LiveMetricValue.TextVal(formatTime(context, boardingFlight.departureEpochMs))))
                    }
                    add(LiveMetricItem("Status", LiveMetricValue.TextVal(boardingFlight.status.take(9))))
                }.take(3)

                publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.TRAVEL,
                        dedupKey = "flight_pre_${boardingFlight.flightNumber}_${boardingFlight.departureEpochMs}",
                        title = "${boardingFlight.flightNumber} · ${boardingFlight.origin} → ${boardingFlight.destination}",
                        shortChipText = chip,
                        whenEpochMs = boardingFlight.departureEpochMs,
                        usesChronometer = true,
                        chronometerCountDown = true,
                        template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0)
                    )
                )
                CalendarEngine.scheduleExactAlarm(
                    context,
                    CalendarEngine.REQ_FLIGHT,
                    ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT,
                    (nowMs + RESYNC_INTERVAL_MS).coerceAtMost(boardingFlight.departureEpochMs + DEPARTURE_SLACK_MS)
                )
            }

            else -> {
                // Cancel only local flight slot so mirrored airline alerts stay intact
                publisher.cancel(FeatureModule.TRAVEL.baseNotificationId)
                val nextFlight = flights.firstOrNull { it.departureEpochMs > nowMs }
                if (nextFlight != null) {
                    CalendarEngine.scheduleExactAlarm(
                        context,
                        CalendarEngine.REQ_FLIGHT,
                        ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT,
                        nextFlight.departureEpochMs - PRE_BOARDING_WINDOW_MS
                    )
                }
            }
        }
    }

    private fun formatTime(context: Context, epochMs: Long): String =
        DateFormat.getTimeFormat(context).format(Date(epochMs))
}
