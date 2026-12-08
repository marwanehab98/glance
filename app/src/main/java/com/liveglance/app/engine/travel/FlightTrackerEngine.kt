package com.liveglance.app.engine.travel

import android.content.Context
import android.text.format.DateFormat
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.engine.calendar.CalendarEngine
import com.liveglance.app.engine.calendar.ScheduleAlarmReceiver
import java.util.Date

object FlightTrackerEngine {

    private const val PRE_BOARDING_WINDOW_MS = 4 * 60 * 60 * 1000L

    suspend fun evaluateAndPublish(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = PreferencesStore(context).currentSettings()
        if (!prefs.isEnabled(FeatureModule.TRAVEL)) return

        val db = AppDatabase.getInstance(context)
        val publisher = LiveUpdatePublisher(context, db)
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
                        shortChipText = if (remMin >= 60) "${remMin / 60}h${remMin % 60}m".take(7) else "${remMin}m",
                        whenEpochMs = activeFlight.arrivalEpochMs,
                        usesChronometer = true,
                        chronometerCountDown = true,
                        template = LiveUpdateTemplate.Progress(
                            body = "In flight · $remText remaining · Arrives ${formatTime(context, activeFlight.arrivalEpochMs)}",
                            progress = pct,
                            segments = listOf(
                                ProgressSegmentSpec(50, 0xFF1A73E8.toInt()),
                                ProgressSegmentSpec(50, 0xFF00BFA5.toInt())
                            ),
                            points = listOf(ProgressPointSpec(50, 0xFF4C5CEB.toInt()))
                        )
                    )
                )
                CalendarEngine.scheduleExactAlarm(
                    context,
                    9016,
                    ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT,
                    (nowMs + 10 * 60_000L).coerceAtMost(activeFlight.arrivalEpochMs + 2_000L)
                )
            }

            boardingFlight != null -> {
                val minsToDep = ((boardingFlight.departureEpochMs - nowMs) / 60_000L).coerceAtLeast(1)
                val chip = if (minsToDep >= 60) "${minsToDep / 60}h${minsToDep % 60}m".take(7) else "${minsToDep}m"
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
                    (nowMs + 10 * 60_000L).coerceAtMost(boardingFlight.departureEpochMs + 5_000L)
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
