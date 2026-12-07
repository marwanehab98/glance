package com.liveglance.app.engine.calendar

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateAction
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.engine.travel.FlightTrackerEngine
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

data class CalendarEventItem(
    val eventId: Long,
    val title: String,
    val beginMs: Long,
    val endMs: Long,
    val location: String,
    val description: String,
    val allDay: Boolean
)

data class DetectedFlight(
    val flightNumber: String,
    val origin: String,
    val destination: String
)

object CalendarEngine {

    private val MEETING_URL_REGEX = Regex(
        """https://(?:meet\.google\.com|[\w.-]*zoom\.us|teams\.microsoft\.com|webex\.com)/\S+""",
        RegexOption.IGNORE_CASE
    )
    private val FLIGHT_NUMBER_REGEX = Regex("""\b([A-Z]{2})\s?(\d{2,4})\b""")
    private val ROUTE_REGEX = Regex("""\b([A-Z]{3})\s*(?:to|->|→|-)\s*([A-Z]{3})\b""")

    fun extractMeetingUrl(location: String, description: String): String? =
        MEETING_URL_REGEX.find("$location $description")?.value?.trimEnd(')', ']', '.', ',')

    fun detectFlightFromEvent(title: String, location: String, description: String): DetectedFlight? {
        val combined = "$title $location $description"
        val lower = combined.lowercase()
        val hasTravelHint = lower.contains("flight") || lower.contains("airline") ||
            lower.contains("boarding") || lower.contains("airport") || lower.contains("رحلة")
        if (!hasTravelHint) return null

        val match = FLIGHT_NUMBER_REGEX.find(combined) ?: return null
        val code = "${match.groupValues[1]}${match.groupValues[2]}"
        val route = ROUTE_REGEX.find(combined)
        return DetectedFlight(
            flightNumber = code,
            origin = route?.groupValues?.getOrNull(1).orEmpty(),
            destination = route?.groupValues?.getOrNull(2).orEmpty()
        )
    }

    suspend fun syncAndPublish(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = PreferencesStore(context).currentSettings()
        val db = AppDatabase.getInstance(context)
        val publisher = LiveUpdatePublisher(context, db)

        val upcomingEnabled = prefs.isEnabled(FeatureModule.UPCOMING)
        val travelEnabled = prefs.isEnabled(FeatureModule.TRAVEL)
        val bedtimeEnabled = prefs.isEnabled(FeatureModule.BEDTIME)

        if (upcomingEnabled || travelEnabled) {
            val events = queryUpcomingEvents(context, nowMs, windowHours = 24)
            var nextAlarmTriggerMs: Long? = null

            // 1. Detect Gmail-synced Calendar flights for #16 Travel
            if (travelEnabled) {
                db.trackedFlightDao().pruneExpiredCalendarFlights(nowMs - 2 * 60 * 60 * 1000L)
                events.forEach { ev ->
                    val detected = detectFlightFromEvent(ev.title, ev.location, ev.description)
                    if (detected != null) {
                        val existing = db.trackedFlightDao().getUpcomingOrActive(nowMs - 60_000L)
                            .any { it.flightNumber.equals(detected.flightNumber, true) && kotlin.math.abs(it.departureEpochMs - ev.beginMs) < 3_600_000L }
                        if (!existing) {
                            db.trackedFlightDao().upsert(
                                TrackedFlightEntity(
                                    flightNumber = detected.flightNumber,
                                    origin = detected.origin.ifBlank { "DEP" },
                                    destination = detected.destination.ifBlank { "ARR" },
                                    departureEpochMs = ev.beginMs,
                                    arrivalEpochMs = ev.endMs.coerceAtLeast(ev.beginMs + 2 * 3_600_000L),
                                    status = "Scheduled",
                                    source = "CALENDAR"
                                )
                            )
                        }
                    }
                }
                FlightTrackerEngine.evaluateAndPublish(context, nowMs)
            }

            // 2. Publish #9 Upcoming event (pre-event countdown OR in-progress bar)
            if (upcomingEnabled) {
                val leadMs = prefs.calendarLeadMinutes * 60_000L
                val nonFlightEvents = events.filter {
                    !it.allDay && (!travelEnabled || detectFlightFromEvent(it.title, it.location, it.description) == null)
                }

                val activeEvent = nonFlightEvents.firstOrNull { nowMs in it.beginMs until it.endMs }
                val imminentEvent = nonFlightEvents.firstOrNull {
                    it.beginMs > nowMs && (it.beginMs - nowMs) <= leadMs
                }

                when {
                    activeEvent != null -> {
                        publishInProgressEvent(context, publisher, activeEvent, nowMs)
                        nextAlarmTriggerMs = minOfNotNull(nextAlarmTriggerMs, activeEvent.endMs + 2_000L)
                    }
                    imminentEvent != null -> {
                        publishPreEventCountdown(context, publisher, imminentEvent, nowMs)
                        nextAlarmTriggerMs = minOfNotNull(nextAlarmTriggerMs, imminentEvent.beginMs + 2_000L)
                    }
                    else -> {
                        publisher.cancelModule(FeatureModule.UPCOMING)
                        val futureEvent = nonFlightEvents.firstOrNull { it.beginMs > nowMs }
                        if (futureEvent != null) {
                            nextAlarmTriggerMs = minOfNotNull(nextAlarmTriggerMs, futureEvent.beginMs - leadMs)
                        }
                    }
                }
            }

            if (nextAlarmTriggerMs != null && nextAlarmTriggerMs > nowMs) {
                scheduleExactAlarm(context, REQ_CALENDAR, ScheduleAlarmReceiver.ACTION_SYNC_CALENDAR, nextAlarmTriggerMs)
            }
        }

        // 3. Optional local #17 Bedtime schedule
        if (bedtimeEnabled && prefs.localBedtimeEnabled) {
            evaluateLocalBedtime(context, publisher, prefs.localBedtimeHour, prefs.localBedtimeMinute, nowMs)
        }
    }

    private suspend fun publishPreEventCountdown(
        context: Context,
        publisher: LiveUpdatePublisher,
        event: CalendarEventItem,
        nowMs: Long
    ) {
        val minsLeft = ((event.beginMs - nowMs) / 60_000L).coerceAtLeast(1)
        val timeRange = "${formatTime(event.beginMs)} – ${formatTime(event.endMs)}"
        val body = buildString {
            append(timeRange)
            if (event.location.isNotBlank()) append(" · ${event.location}")
        }
        val actions = buildEventActions(context, event)

        publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.UPCOMING,
                dedupKey = "cal_pre_${event.eventId}_${event.beginMs}",
                title = event.title.ifBlank { "Upcoming event" },
                shortChipText = "${minsLeft}m",
                whenEpochMs = event.beginMs,
                template = LiveUpdateTemplate.Standard(body),
                actions = actions,
                contentIntent = calendarOpenIntent(context, event.eventId)
            )
        )
    }

    private suspend fun publishInProgressEvent(
        context: Context,
        publisher: LiveUpdatePublisher,
        event: CalendarEventItem,
        nowMs: Long
    ) {
        val totalMs = (event.endMs - event.beginMs).coerceAtLeast(60_000L)
        val elapsedMs = (nowMs - event.beginMs).coerceIn(0L, totalMs)
        val progress = ((elapsedMs * 100L) / totalMs).toInt().coerceIn(5, 99)
        val minsLeft = ((event.endMs - nowMs) / 60_000L).coerceAtLeast(1)
        val actions = buildEventActions(context, event)

        publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.UPCOMING,
                dedupKey = "cal_live_${event.eventId}_${event.beginMs}",
                title = event.title.ifBlank { "In progress" },
                shortChipText = "${minsLeft}m",
                whenEpochMs = event.endMs,
                template = LiveUpdateTemplate.Progress(
                    body = "In progress · ends in ${minsLeft} min (${formatTime(event.endMs)})",
                    progress = progress,
                    segments = listOf(
                        ProgressSegmentSpec(50, 0xFF4C5CEB.toInt()),
                        ProgressSegmentSpec(50, 0xFF2979FF.toInt())
                    )
                ),
                actions = actions,
                contentIntent = calendarOpenIntent(context, event.eventId)
            )
        )
    }

    private suspend fun evaluateLocalBedtime(
        context: Context,
        publisher: LiveUpdatePublisher,
        bedHour: Int,
        bedMinute: Int,
        nowMs: Long
    ) {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMs), zone)
        var target = LocalDateTime.of(now.toLocalDate(), LocalTime.of(bedHour, bedMinute))
        if (target.isBefore(now)) target = target.plusDays(1)
        val targetMs = target.atZone(zone).toInstant().toEpochMilli()
        val diffMin = (targetMs - nowMs) / 60_000L

        if (diffMin in 1..30) {
            val am = context.getSystemService(AlarmManager::class.java)
            val nextAlarmMs = am?.nextAlarmClock?.triggerTime
            val metrics = buildList {
                add(LiveMetricItem("Bedtime", LiveMetricValue.CountdownVal(targetMs)))
                if (nextAlarmMs != null) {
                    add(LiveMetricItem("Alarm", LiveMetricValue.TextVal(formatTime(nextAlarmMs))))
                }
            }
            publisher.publish(
                LiveUpdateRequest(
                    module = FeatureModule.BEDTIME,
                    dedupKey = "bedtime_local_${LocalDate.now()}",
                    title = "Upcoming bedtime",
                    shortChipText = "${diffMin}m",
                    whenEpochMs = targetMs,
                    template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0)
                )
            )
            scheduleExactAlarm(context, REQ_BEDTIME, ScheduleAlarmReceiver.ACTION_SYNC_BEDTIME, targetMs + 5_000L)
        } else {
            publisher.cancelModule(FeatureModule.BEDTIME)
            val triggerAt = (targetMs - 30 * 60_000L).coerceAtLeast(nowMs + 60_000L)
            scheduleExactAlarm(context, REQ_BEDTIME, ScheduleAlarmReceiver.ACTION_SYNC_BEDTIME, triggerAt)
        }
    }

    private fun buildEventActions(context: Context, event: CalendarEventItem): List<LiveUpdateAction> {
        val list = mutableListOf<LiveUpdateAction>()
        val meetUrl = extractMeetingUrl(event.location, event.description)
        if (meetUrl != null) {
            val pi = PendingIntent.getActivity(
                context,
                (event.eventId.toInt() and 0xFFF) + 3000,
                Intent(Intent.ACTION_VIEW, meetUrl.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            list += LiveUpdateAction("Join call", pi)
        } else if (event.location.isNotBlank()) {
            val geoUri = "geo:0,0?q=${Uri.encode(event.location)}".toUri()
            val pi = PendingIntent.getActivity(
                context,
                (event.eventId.toInt() and 0xFFF) + 4000,
                Intent(Intent.ACTION_VIEW, geoUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            list += LiveUpdateAction("Navigate", pi)
        }
        return list
    }

    private fun calendarOpenIntent(context: Context, eventId: Long): PendingIntent {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val intent = Intent(Intent.ACTION_VIEW).setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context,
            (eventId.toInt() and 0xFFF) + 5000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun queryUpcomingEvents(context: Context, nowMs: Long, windowHours: Long): List<CalendarEventItem> {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()

        val start = nowMs - 2 * 60 * 60 * 1000L
        val end = nowMs + windowHours * 60 * 60 * 1000L
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, start)
        ContentUris.appendId(uriBuilder, end)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.ALL_DAY
        )

        val results = mutableListOf<CalendarEventItem>()
        runCatching {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    results += CalendarEventItem(
                        eventId = cursor.getLong(0),
                        title = cursor.getString(1).orEmpty(),
                        beginMs = cursor.getLong(2),
                        endMs = cursor.getLong(3),
                        location = cursor.getString(4).orEmpty(),
                        description = cursor.getString(5).orEmpty(),
                        allDay = cursor.getInt(6) != 0
                    )
                }
            }
        }
        return results
    }

    fun scheduleExactAlarm(context: Context, reqCode: Int, action: String, triggerAtMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            Intent(context, ScheduleAlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            if (am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }
    }

    private fun formatTime(epochMs: Long): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epochMs))

    private fun minOfNotNull(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }

    private const val REQ_CALENDAR = 9010
    private const val REQ_BEDTIME = 9017
}
