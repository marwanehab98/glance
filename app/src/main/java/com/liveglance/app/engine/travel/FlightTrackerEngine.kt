package com.liveglance.app.engine.travel

import android.content.Context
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
                        template = LiveUpdateTemplate.Progress(
                            body = "In flight · $remText remaining · Arrives ${formatTime(activeFlight.arrivalEpochMs)}",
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
                    add(LiveMetricItem("Departs", LiveMetricValue.TextVal(formatTime(boardingFlight.departureEpochMs))))
                    if (boardingFlight.gate.isNotBlank()) {
                        add(LiveMetricItem("Gate", LiveMetricValue.TextVal(boardingFlight.gate)))
                    } else if (boardingFlight.terminal.isNotBlank()) {
                        add(LiveMetricItem("Term", LiveMetricValue.TextVal(boardingFlight.terminal)))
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
                        template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0)
                    )
                )
                CalendarEngine.scheduleExactAlarm(
                    context,
                    9016,
                    ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT,
                    boardingFlight.departureEpochMs + 5_000L
                )
            }

            else -> {
                publisher.cancelModule(FeatureModule.TRAVEL)
                val nextFlight = flights.firstOrNull { it.departureEpochMs > nowMs }
                if (nextFlight != null) {
                    CalendarEngine.scheduleExactAlarm(
                        context,
                        9016,
                        ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT,
                        nextFlight.departureEpochMs - PRE_BOARDING_WINDOW_MS
                    )
                }
            }
        }
    }

    private fun formatTime(epochMs: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))
}
