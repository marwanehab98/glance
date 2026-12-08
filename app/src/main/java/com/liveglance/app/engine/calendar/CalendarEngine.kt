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
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateAction
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.LiveUpdateValidator
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.core.util.logOnFailure
import com.liveglance.app.engine.travel.FlightTrackerEngine
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

data class CalendarEventItem(
    val eventId: Long,
    val title: String,
    val beginMs: Long,
    val endMs: Long,
    val location: String,
    val description: String,
    val allDay: Boolean,
    val reminderMinutes: List<Int> = emptyList()
)

data class DetectedFlight(
    val flightNumber: String,
    val origin: String,
    val destination: String
)

internal sealed interface CalendarAlertDecision {
    data class InProgress(val event: CalendarEventItem) : CalendarAlertDecision
    data class Imminent(val event: CalendarEventItem) : CalendarAlertDecision
    data class CustomReminder(
        val event: CalendarEventItem,
        val reminderMinutes: Int,
        val triggerMs: Long,
        val expiresAtMs: Long,
        val displayStartMs: Long
    ) : CalendarAlertDecision
}

internal data class CalendarEvalResult(
    val activeDecision: CalendarAlertDecision?,
    val nextAlarmMs: Long?
)

object CalendarEngine {
    private const val SHOW_DAYS_AFTER_MINUTES = 23 * 60
    private const val ALARM_SLACK_MS = 2_000L
    private const val BEDTIME_ALARM_SLACK_MS = 5_000L
    private const val EVENT_REQ_MASK = 0xFFF
    private const val REQ_EVENT_OPEN_BASE = 5000
    private const val SQL_IN_BATCH_SIZE = 200

    // Instances projection column indices
    private const val COL_END = 3
    private const val COL_LOCATION = 4
    private const val COL_DESCRIPTION = 5
    private const val COL_ALL_DAY = 6
    private const val TAG = "CalendarEngine"

    private val MEETING_URL_REGEX = Regex(
        """https://(?:meet\.google\.com|[\w.-]*zoom\.us|teams\.microsoft\.com|webex\.com)/\S+""",
        RegexOption.IGNORE_CASE
    )
    private val FLIGHT_NUMBER_REGEX = Regex("""\b([A-Z]{2})\s?(\d{2,4})\b""")
    private val ROUTE_REGEX = Regex("""\b([A-Z]{3})\s*(?:to|->|→|-)\s*([A-Z]{3})\b""")
    private const val CUSTOM_REMINDER_WINDOW_MS = 2 * 60 * 60 * 1000L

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

    /**
     * Converts Android CalendarContract's UTC-midnight all-day timestamp into local midnight
     * of that calendar date so all-day reminders fire at the user's local clock time.
     */
    internal fun normalizeAllDayMidnightMs(
        utcBeginMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val utcDate = Instant.ofEpochMilli(utcBeginMs).atZone(ZoneOffset.UTC).toLocalDate()
        return utcDate.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    @Suppress("ComplexCondition")
    internal fun formatCountdownChip(
        event: CalendarEventItem,
        targetStartMs: Long,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val lower = "${event.title} ${event.description}".lowercase()
        if (lower.contains("birthday") || lower.contains("b-day") || lower.contains("bday") || lower.contains("عيد ميلاد")) {
            return "B-day"
        }
        val diffMs = (targetStartMs - nowMs).coerceAtLeast(0L)
        if (event.allDay) {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val eventDate = Instant.ofEpochMilli(targetStartMs).atZone(zone).toLocalDate()
            if (eventDate == today) return "Today"
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, eventDate).coerceAtLeast(1)
            return "${days}d".take(LiveUpdateValidator.MAX_CHIP_CHARS)
        }
        val totalMin = (diffMs / 60_000L).coerceAtLeast(1)
        return when {
            totalMin >= SHOW_DAYS_AFTER_MINUTES -> {
                val days = ((totalMin + 12 * 60) / (24 * 60)).coerceAtLeast(1)
                "${days}d"
            }
            totalMin >= 60 -> {
                val h = totalMin / 60
                val m = totalMin % 60
                val label = if (m == 0L || h >= 10L) "${h}h" else "${h}h${m}m"
                label.take(LiveUpdateValidator.MAX_CHIP_CHARS)
            }
            else -> "${totalMin}m"
        }
    }

    @Suppress("ComplexCondition", "CyclomaticComplexMethod", "LongMethod")
    internal fun evaluateEvents(
        events: List<CalendarEventItem>,
        defaultLeadMinutes: Int,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): CalendarEvalResult {
        val leadMs = defaultLeadMinutes * 60_000L
        var nextAlarmMs: Long? = null

        val timedEvents = events.filter { !it.allDay }

        // 1. In-progress timed event takes top priority
        val activeEvent = timedEvents.firstOrNull { nowMs in it.beginMs until it.endMs }
        if (activeEvent != null) {
            val nextRefresh = minOf(activeEvent.endMs + 2_000L, nowMs + 5 * 60_000L)
            nextAlarmMs = minOfNotNull(nextAlarmMs, nextRefresh)
            return CalendarEvalResult(CalendarAlertDecision.InProgress(activeEvent), nextAlarmMs)
        }

        // 2. Imminent timed event within global lead window
        val imminentEvent = timedEvents.firstOrNull { it.beginMs > nowMs && (it.beginMs - nowMs) <= leadMs }
        if (imminentEvent != null) {
            val nextRefresh = minOf(imminentEvent.beginMs + 2_000L, nowMs + 5 * 60_000L)
            nextAlarmMs = minOfNotNull(nextAlarmMs, nextRefresh)
            return CalendarEvalResult(CalendarAlertDecision.Imminent(imminentEvent), nextAlarmMs)
        }

        // 3. Per-event CalendarContract.Reminders (including 1-day/2-hour alerts & all-day birthdays)
        var bestReminder: CalendarAlertDecision.CustomReminder? = null
        for (ev in events) {
            if (!ev.allDay && ev.beginMs > nowMs) {
                val globalTrigger = ev.beginMs - leadMs
                if (globalTrigger > nowMs) {
                    nextAlarmMs = minOfNotNull(nextAlarmMs, globalTrigger)
                }
            }
            if (ev.reminderMinutes.isEmpty()) continue

            val displayStartMs = if (ev.allDay) normalizeAllDayMidnightMs(ev.beginMs, zone) else ev.beginMs
            val eventEndMs = if (ev.allDay) {
                val utcDate = Instant.ofEpochMilli(ev.beginMs).atZone(ZoneOffset.UTC).toLocalDate()
                utcDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            } else {
                ev.beginMs
            }

            for (rawMin in ev.reminderMinutes) {
                val effectiveMin = if (rawMin == CalendarContract.Reminders.MINUTES_DEFAULT) {
                    defaultLeadMinutes
                } else {
                    rawMin
                }
                val triggerMs = displayStartMs - effectiveMin * 60_000L
                val expiresAtMs = if (ev.allDay) {
                    eventEndMs
                } else {
                    minOf(eventEndMs, triggerMs + CUSTOM_REMINDER_WINDOW_MS)
                }

                if (nowMs in triggerMs until expiresAtMs) {
                    val candidate = CalendarAlertDecision.CustomReminder(
                        event = ev,
                        reminderMinutes = effectiveMin,
                        triggerMs = triggerMs,
                        expiresAtMs = expiresAtMs,
                        displayStartMs = displayStartMs
                    )
                    // Prefer the reminder with the soonest event start time (or latest trigger if tied)
                    if (bestReminder == null ||
                        candidate.displayStartMs < bestReminder.displayStartMs ||
                        (candidate.displayStartMs == bestReminder.displayStartMs && candidate.triggerMs > bestReminder.triggerMs)
                    ) {
                        bestReminder = candidate
                    }
                    nextAlarmMs = minOfNotNull(nextAlarmMs, expiresAtMs + ALARM_SLACK_MS)
                } else if (triggerMs > nowMs) {
                    nextAlarmMs = minOfNotNull(nextAlarmMs, triggerMs)
                }
            }
        }

        return CalendarEvalResult(activeDecision = bestReminder, nextAlarmMs = nextAlarmMs)
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
    suspend fun syncAndPublish(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val container = LiveGlanceApp.container(context)
        val prefs = container.preferencesStore.fastCurrentSettings()
        val db = container.db
        val publisher = container.publisher

        val upcomingEnabled = prefs.isEnabled(FeatureModule.UPCOMING)
        val travelEnabled = prefs.isEnabled(FeatureModule.TRAVEL)
        val bedtimeEnabled = prefs.isEnabled(FeatureModule.BEDTIME)

        if (upcomingEnabled || travelEnabled) {
            val events = queryUpcomingEvents(context, nowMs, windowHours = 24L * 7L)
            var nextAlarmTriggerMs: Long? = null

            // 1. Detect Gmail-synced Calendar flights for #16 Travel (within 24h)
            if (travelEnabled) {
                db.trackedFlightDao().pruneExpiredCalendarFlights(nowMs - 2 * 60 * 60 * 1000L)
                val existingFlights = db.trackedFlightDao().getUpcomingOrActive(nowMs - 60_000L).toMutableList()
                val flightCutoff = nowMs + 24 * 60 * 60 * 1000L
                events.filter { it.beginMs <= flightCutoff }.forEach { ev ->
                    val detected = detectFlightFromEvent(ev.title, ev.location, ev.description)
                    if (detected != null) {
                        val existing = existingFlights.any {
                            it.flightNumber.equals(detected.flightNumber, true) &&
                                kotlin.math.abs(it.departureEpochMs - ev.beginMs) < 3_600_000L
                        }
                        if (!existing) {
                            val newFlight = TrackedFlightEntity(
                                flightNumber = detected.flightNumber,
                                origin = detected.origin.ifBlank { "DEP" },
                                destination = detected.destination.ifBlank { "ARR" },
                                departureEpochMs = ev.beginMs,
                                arrivalEpochMs = ev.endMs.coerceAtLeast(ev.beginMs + 2 * 3_600_000L),
                                status = "Scheduled",
                                source = "CALENDAR"
                            )
                            db.trackedFlightDao().upsert(newFlight)
                            existingFlights.add(newFlight)
                        }
                    }
                }
                FlightTrackerEngine.evaluateAndPublish(context, nowMs)
            } else {
                cancelAlarm(context, REQ_FLIGHT, ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT)
                publisher.cancelModule(FeatureModule.TRAVEL)
            }

            // 2. Publish #9 Upcoming event (in-progress bar, imminent countdown, OR per-event CalendarContract.Reminders)
            if (upcomingEnabled) {
                val nonFlightEvents = events.filter {
                    !travelEnabled || detectFlightFromEvent(it.title, it.location, it.description) == null
                }
                val eval = evaluateEvents(
                    events = nonFlightEvents,
                    defaultLeadMinutes = prefs.calendarLeadMinutes,
                    nowMs = nowMs
                )
                nextAlarmTriggerMs = minOfNotNull(nextAlarmTriggerMs, eval.nextAlarmMs)

                when (val decision = eval.activeDecision) {
                    is CalendarAlertDecision.InProgress -> {
                        publishInProgressEvent(context, publisher, decision.event, nowMs)
                    }
                    is CalendarAlertDecision.Imminent -> {
                        publishPreEventCountdown(context, publisher, decision.event, nowMs)
                    }
                    is CalendarAlertDecision.CustomReminder -> {
                        publishCustomReminder(context, publisher, decision, nowMs)
                    }
                    null -> {
                        // Cancel only local CalendarEngine slot so mirrored Tasks/Calendar alerts stay intact
                        publisher.cancel(FeatureModule.UPCOMING.baseNotificationId)
                    }
                }
            }

            if (nextAlarmTriggerMs != null && nextAlarmTriggerMs > nowMs) {
                scheduleExactAlarm(context, REQ_CALENDAR, ScheduleAlarmReceiver.ACTION_SYNC_CALENDAR, nextAlarmTriggerMs)
            } else if (!upcomingEnabled) {
                cancelAlarm(context, REQ_CALENDAR, ScheduleAlarmReceiver.ACTION_SYNC_CALENDAR)
            }
        } else {
            cancelAlarm(context, REQ_CALENDAR, ScheduleAlarmReceiver.ACTION_SYNC_CALENDAR)
            cancelAlarm(context, REQ_FLIGHT, ScheduleAlarmReceiver.ACTION_SYNC_FLIGHT)
        }

        // 3. Optional local #17 Bedtime schedule
        if (bedtimeEnabled && prefs.localBedtimeEnabled) {
            evaluateLocalBedtime(context, publisher, prefs.localBedtimeHour, prefs.localBedtimeMinute, nowMs)
        } else {
            cancelAlarm(context, REQ_BEDTIME, ScheduleAlarmReceiver.ACTION_SYNC_BEDTIME)
            if (!bedtimeEnabled) {
                publisher.cancelModule(FeatureModule.BEDTIME)
            } else {
                publisher.cancel(FeatureModule.BEDTIME.baseNotificationId)
            }
        }
    }

    private suspend fun publishPreEventCountdown(
        context: Context,
        publisher: LiveUpdatePublisher,
        event: CalendarEventItem,
        nowMs: Long
    ) {
        val minsLeft = ((event.beginMs - nowMs) / 60_000L).coerceAtLeast(1)
        val timeRange = "${formatTime(context, event.beginMs)} – ${formatTime(context, event.endMs)}"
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
                usesChronometer = true,
                chronometerCountDown = true,
                template = LiveUpdateTemplate.Standard(body),
                actions = actions,
                contentIntent = calendarOpenIntent(context, event.eventId),
                sourceApp = "Calendar"
            )
        )
    }

    private suspend fun publishCustomReminder(
        context: Context,
        publisher: LiveUpdatePublisher,
        decision: CalendarAlertDecision.CustomReminder,
        nowMs: Long
    ) {
        val event = decision.event
        val zone = ZoneId.systemDefault()
        val chip = formatCountdownChip(event, decision.displayStartMs, nowMs, zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val eventDate = Instant.ofEpochMilli(decision.displayStartMs).atZone(zone).toLocalDate()
        val dayPrefix = when (eventDate) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(decision.displayStartMs))
        }
        val body = buildString {
            if (event.allDay) {
                append("$dayPrefix · All day")
            } else {
                append("$dayPrefix · ${formatTime(context, event.beginMs)} – ${formatTime(context, event.endMs)}")
            }
            if (event.location.isNotBlank()) append(" · ${event.location}")
        }
        val actions = buildEventActions(context, event)
        val remainingMs = (decision.expiresAtMs - nowMs).coerceAtLeast(15 * 60_000L)

        publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.UPCOMING,
                dedupKey = "cal_rem_${event.eventId}_${event.beginMs}_${decision.reminderMinutes}",
                title = event.title.ifBlank { if (chip == "B-day") "Birthday" else "Upcoming event" },
                shortChipText = chip,
                whenEpochMs = if (event.allDay) null else event.beginMs,
                template = LiveUpdateTemplate.Standard(body),
                actions = actions,
                contentIntent = calendarOpenIntent(context, event.eventId),
                dismissCooldownMs = remainingMs,
                sourceApp = "Calendar"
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
                usesChronometer = true,
                chronometerCountDown = true,
                template = LiveUpdateTemplate.Progress(
                    body = "In progress · ends in ${minsLeft} min (${formatTime(context, event.endMs)})",
                    progress = progress,
                    segments = listOf(
                        ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFF4C5CEB.toInt()),
                        ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFF2979FF.toInt())
                    )
                ),
                actions = actions,
                contentIntent = calendarOpenIntent(context, event.eventId),
                sourceApp = "Calendar"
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
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        var target = LocalDateTime.of(now.toLocalDate(), LocalTime.of(bedHour, bedMinute))
        if (target.isBefore(now)) target = target.plusDays(1)
        val targetMs = target.atZone(zone).toInstant().toEpochMilli()
        val diffMin = (targetMs - nowMs) / 60_000L

        if (targetMs > nowMs && diffMin in 0..30) {
            val am = context.getSystemService(AlarmManager::class.java)
            val nextAlarmMs = am?.nextAlarmClock?.triggerTime
            val metrics = buildList {
                add(LiveMetricItem("Bedtime", LiveMetricValue.CountdownVal(targetMs)))
                if (nextAlarmMs != null) {
                    add(LiveMetricItem("Alarm", LiveMetricValue.TextVal(formatTime(context, nextAlarmMs))))
                }
            }
            val displayMin = diffMin.coerceAtLeast(1)
            publisher.publish(
                LiveUpdateRequest(
                    module = FeatureModule.BEDTIME,
                    dedupKey = "bedtime_local_${now.toLocalDate()}",
                    title = "Upcoming bedtime",
                    shortChipText = "${displayMin}m",
                    whenEpochMs = targetMs,
                    template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0)
                )
            )
            scheduleExactAlarm(context, REQ_BEDTIME, ScheduleAlarmReceiver.ACTION_SYNC_BEDTIME, targetMs + BEDTIME_ALARM_SLACK_MS)
        } else {
            // Cancel only local bedtime slot so mirrored Google Clock bedtime stays intact
            publisher.cancel(FeatureModule.BEDTIME.baseNotificationId)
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
            (eventId.toInt() and EVENT_REQ_MASK) + REQ_EVENT_OPEN_BASE,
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

        val start = nowMs - 24 * 60 * 60 * 1000L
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

        val rawEvents = mutableListOf<CalendarEventItem>()
        runCatching {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    rawEvents += CalendarEventItem(
                        eventId = cursor.getLong(0),
                        title = cursor.getString(1).orEmpty(),
                        beginMs = cursor.getLong(2),
                        endMs = cursor.getLong(COL_END),
                        location = cursor.getString(COL_LOCATION).orEmpty(),
                        description = cursor.getString(COL_DESCRIPTION).orEmpty(),
                        allDay = cursor.getInt(COL_ALL_DAY) != 0
                    )
                }
            }
        }.logOnFailure(TAG, "queryUpcomingEvents failed")
        if (rawEvents.isEmpty()) return emptyList()

        val remindersByEventId = queryRemindersForEvents(context, rawEvents.map { it.eventId }.distinct())
        return rawEvents.map { ev ->
            ev.copy(reminderMinutes = remindersByEventId[ev.eventId].orEmpty())
        }
    }

    private fun queryRemindersForEvents(
        context: Context,
        eventIds: List<Long>
    ): Map<Long, List<Int>> {
        if (eventIds.isEmpty()) return emptyMap()
        val result = mutableMapOf<Long, MutableList<Int>>()
        val projection = arrayOf(
            CalendarContract.Reminders.EVENT_ID,
            CalendarContract.Reminders.MINUTES,
            CalendarContract.Reminders.METHOD
        )
        // Batch IN-clause queries safely (SQLite max host parameters)
        eventIds.chunked(SQL_IN_BATCH_SIZE).forEach { batch ->
            val placeholders = batch.joinToString(",") { "?" }
            val selection = "${CalendarContract.Reminders.EVENT_ID} IN ($placeholders)"
            val args = batch.map { it.toString() }.toTypedArray()
            runCatching {
                context.contentResolver.query(
                    CalendarContract.Reminders.CONTENT_URI,
                    projection,
                    selection,
                    args,
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val eventId = cursor.getLong(0)
                        val minutes = cursor.getInt(1)
                        val method = cursor.getInt(2)
                        val isAlertMethod = method == CalendarContract.Reminders.METHOD_DEFAULT ||
                            method == CalendarContract.Reminders.METHOD_ALERT ||
                            method == CalendarContract.Reminders.METHOD_ALARM
                        if (isAlertMethod) {
                            result.getOrPut(eventId) { mutableListOf() }.add(minutes)
                        }
                    }
                }
            }.logOnFailure(TAG, "queryReminderMinutes failed")
        }
        return result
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
        }.logOnFailure(TAG, "scheduleExactAlarm($action) failed")
    }

    fun cancelAlarm(context: Context, reqCode: Int, action: String) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            Intent(context, ScheduleAlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        runCatching { am.cancel(pi) }
        runCatching { pi.cancel() }
    }

    private fun formatTime(context: Context, epochMs: Long): String =
        DateFormat.getTimeFormat(context).format(Date(epochMs))

    private fun minOfNotNull(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }

    const val REQ_CALENDAR = 9010
    const val REQ_FLIGHT = 9016
    const val REQ_BEDTIME = 9017
    const val REQ_SPORTS_LIVE = 9018
}
