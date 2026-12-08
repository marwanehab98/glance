package com.liveglance.app.core.liveupdate

import com.liveglance.app.core.util.GlanceLog
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.MainActivity
import com.liveglance.app.core.data.ActivityLogEntity
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.FeatureModule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Locale

data class PublishResult(
    val posted: Boolean,
    val promotableCharacteristics: Boolean,
    val systemAllowsPromotion: Boolean,
    val skippedReason: String? = null
)

class LiveUpdatePublisher(
    context: Context,
    private val db: AppDatabase = AppDatabase.getInstance(context.applicationContext),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val appContext: Context = context.applicationContext

    /**
     * Per-instance (not process-wide) so every publisher bound to a fresh NotificationManager
     * (e.g. a new test Application) re-creates its channels; the container keeps one per process.
     */
    @Volatile
    private var channelsInitialized = false
    private val notificationManager: NotificationManager =
        appContext.getSystemService(NotificationManager::class.java)

    fun ensureChannels(force: Boolean = false) {
        if (channelsInitialized && !force) return
        FeatureModule.entries.forEach { module ->
            val importance = if (module == FeatureModule.SEVERE_ALERTS) {
                NotificationManager.IMPORTANCE_HIGH
            } else {
                NotificationManager.IMPORTANCE_DEFAULT
            }
            val channel = NotificationChannel(module.channelId, appContext.getString(module.channelNameRes), importance).apply {
                description = appContext.getString(module.subtitleRes)
                setShowBadge(false)
                enableVibration(module == FeatureModule.SEVERE_ALERTS)
                if (module != FeatureModule.SEVERE_ALERTS) {
                    setSound(null, null)
                }
            }
            notificationManager.createNotificationChannel(channel)
        }
        channelsInitialized = true
    }

    fun canPostPromotedNotifications(): Boolean =
        runCatching { notificationManager.canPostPromotedNotifications() }.getOrDefault(false)

    fun hasNotificationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    suspend fun isDismissed(dedupKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        db.dismissedAlertDao().pruneExpired(nowMs)
        val existing = db.dismissedAlertDao().find(dedupKey) ?: return false
        return existing.expiresAtMs > nowMs
    }

    @Suppress("LongMethod")
    suspend fun publish(
        request: LiveUpdateRequest,
        bypassDismissCheck: Boolean = false
    ): PublishResult {
        ensureChannels()

        val validationIssues = LiveUpdateValidator.validate(request)
        if (validationIssues.isNotEmpty()) {
            GlanceLog.w(TAG, "Invalid LiveUpdateRequest for ${request.module.key}: $validationIssues")
            return PublishResult(
                posted = false,
                promotableCharacteristics = false,
                systemAllowsPromotion = canPostPromotedNotifications(),
                skippedReason = validationIssues.joinToString("; ")
            )
        }

        if (!bypassDismissCheck && isDismissed(request.dedupKey)) {
            return PublishResult(
                posted = false,
                promotableCharacteristics = false,
                systemAllowsPromotion = canPostPromotedNotifications(),
                skippedReason = "Dismissed by user (cooldown active)"
            )
        }

        val notification = buildNotification(request)
        val promotable = runCatching { notification.hasPromotableCharacteristics() }.getOrDefault(true)
        val systemAllows = canPostPromotedNotifications()

        if (!hasNotificationPermission()) {
            return PublishResult(
                posted = false,
                promotableCharacteristics = promotable,
                systemAllowsPromotion = systemAllows,
                skippedReason = "POST_NOTIFICATIONS not granted"
            )
        }

        notificationManager.notify(request.notificationId, notification)

        val (bodyPreview, templateName) = when (val t = request.template) {
            is LiveUpdateTemplate.Standard -> t.body to "STANDARD"
            is LiveUpdateTemplate.BigText -> t.summary to "BIG_TEXT"
            is LiveUpdateTemplate.Progress -> t.body to "PROGRESS"
            is LiveUpdateTemplate.Metric -> {
                val summary = t.metrics.joinToString(" · ") { m ->
                    "${m.label}: ${formatMetricPlain(m.value)}"
                }
                summary to "METRIC"
            }
        }

        val chipLabel = LiveUpdateValidator.sanitizeChipText(request.shortChipText)
            ?: if (request.usesChronometer) "Live" else ""

        withContext(ioDispatcher) {
            db.withTransaction {
                db.activityLogDao().markInactiveByNotificationId(request.notificationId)
                db.activityLogDao().insert(
                    ActivityLogEntity(
                        moduleKey = request.module.key,
                        title = request.title,
                        body = bodyPreview,
                        chipText = chipLabel,
                        templateType = templateName,
                        sourceApp = request.sourceApp,
                        timestampMs = System.currentTimeMillis(),
                        active = true,
                        notificationId = request.notificationId
                    )
                )
                db.activityLogDao().pruneOld()
            }
        }

        return PublishResult(
            posted = true,
            promotableCharacteristics = promotable,
            systemAllowsPromotion = systemAllows
        )
    }

    suspend fun cancel(notificationId: Int) {
        notificationManager.cancel(notificationId)
        withContext(ioDispatcher) {
            db.activityLogDao().markInactiveByNotificationId(notificationId)
        }
    }

    suspend fun cancelModule(module: FeatureModule) {
        notificationManager.cancel(module.baseNotificationId)
        runCatching {
            notificationManager.activeNotifications
                .filter { module.ownsNotificationId(it.id) }
                .forEach { notificationManager.cancel(it.id) }
        }
        withContext(ioDispatcher) {
            db.activityLogDao().markInactiveByModule(module.key)
        }
    }

    fun cancelModuleAsync(module: FeatureModule) {
        notificationManager.cancel(module.baseNotificationId)
        runCatching {
            notificationManager.activeNotifications
                .filter { module.ownsNotificationId(it.id) }
                .forEach { notificationManager.cancel(it.id) }
        }
        LiveGlanceApp.appScope.launch(ioDispatcher) {
            db.activityLogDao().markInactiveByModule(module.key)
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
    fun buildNotification(request: LiveUpdateRequest): Notification {
        val title = request.title.ifBlank { appContext.getString(request.module.titleRes) }
        val builder = Notification.Builder(appContext, request.module.channelId)
            .setSmallIcon(request.smallIconRes ?: request.module.notifIconRes)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setColorized(false)
            .setGroupSummary(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(categoryFor(request.module))
            .setContentIntent(request.contentIntent ?: defaultLaunchIntent())
            .setDeleteIntent(
                createDismissPendingIntent(
                    notificationId = request.notificationId,
                    dedupKey = request.dedupKey,
                    cooldownMs = request.dismissCooldownMs
                )
            )

        request.subText?.takeIf { it.isNotBlank() }?.let { builder.setSubText(it) }
        request.largeIcon?.let { builder.setLargeIcon(it) }

        // Request Live Update promotion (Android 16.0+ via extra, 16.1+/17/18 via typed setter)
        // Prefer each notification's own module smallIcon (e.g. flashlight, weather, flight)
        // in the card circle instead of repeating the LiveGlance app launcher icon (Android 17+).
        val promoExtras = Bundle().apply {
            putBoolean("android.requestPromotedOngoing", true)
            putBoolean("android.app.preferSmallIcon", true)
        }
        builder.addExtras(promoExtras)
        if (Build.VERSION.SDK_INT >= API_METRIC_STYLE || Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            runCatching { builder.setRequestPromotedOngoing(true) }
        }

        // Status bar chip: shortCriticalText OR MetricStyle critical metric OR when/chronometer
        val sanitizedChip = LiveUpdateValidator.sanitizeChipText(request.shortChipText)
        if (sanitizedChip != null) {
            builder.setShortCriticalText(sanitizedChip)
        }

        // Avoid duplicate header timer when MetricStyle (API 37+) already renders a TimeDifference metric
        val metricHandlesTime = Build.VERSION.SDK_INT >= API_METRIC_STYLE &&
            request.template is LiveUpdateTemplate.Metric &&
            request.template.metrics.any {
                it.value is LiveMetricValue.CountdownVal || it.value is LiveMetricValue.StopwatchVal
            }

        if (request.whenEpochMs != null && !metricHandlesTime) {
            builder.setWhen(request.whenEpochMs)
            builder.setShowWhen(true)
            if (request.usesChronometer) {
                builder.setUsesChronometer(true)
                builder.setChronometerCountDown(request.chronometerCountDown)
            }
        } else {
            builder.setShowWhen(false)
        }

        // Apply Live Update template
        when (val template = request.template) {
            is LiveUpdateTemplate.Standard -> {
                builder.setContentText(template.body)
            }

            is LiveUpdateTemplate.BigText -> {
                builder.setContentText(template.summary)
                builder.setStyle(
                    Notification.BigTextStyle()
                        .bigText(template.expandedText)
                        .setBigContentTitle(title)
                )
            }

            is LiveUpdateTemplate.Progress -> {
                builder.setContentText(template.body)
                val progressStyle = Notification.ProgressStyle()
                    .setStyledByProgress(true)
                    .setProgressIndeterminate(template.indeterminate)

                if (!template.indeterminate) {
                    template.segments.forEach { seg ->
                        if (seg.length > 0) {
                            progressStyle.addProgressSegment(
                                Notification.ProgressStyle.Segment(seg.length)
                                    .setColor(seg.colorArgb)
                            )
                        }
                    }
                    template.points.forEach { pt ->
                        progressStyle.addProgressPoint(
                            Notification.ProgressStyle.Point(pt.position)
                                .setColor(pt.colorArgb)
                        )
                    }
                    val maxProgress = template.segments.sumOf { it.length }.coerceAtLeast(1)
                    progressStyle.setProgress(template.progress.coerceIn(0, maxProgress))
                }
                template.startIconBitmap?.let {
                    progressStyle.setProgressStartIcon(android.graphics.drawable.Icon.createWithBitmap(it))
                }
                template.endIconBitmap?.let {
                    progressStyle.setProgressEndIcon(android.graphics.drawable.Icon.createWithBitmap(it))
                }
                template.trackerIconRes?.let { resId ->
                    progressStyle.setProgressTrackerIcon(android.graphics.drawable.Icon.createWithResource(appContext, resId))
                }
                builder.setStyle(progressStyle)
            }

            is LiveUpdateTemplate.Metric -> {
                val safeMetrics = template.metrics.take(LiveUpdateValidator.MAX_METRICS)
                if (Build.VERSION.SDK_INT >= API_METRIC_STYLE && safeMetrics.isNotEmpty()) {
                    val metricStyle = Notification.MetricStyle()
                    safeMetrics.forEach { item ->
                        val label = LiveUpdateValidator.sanitizeMetricLabel(item.label)
                        val platformVal: Notification.Metric.MetricValue = when (val v = item.value) {
                            is LiveMetricValue.IntVal -> if (v.unit.isNullOrBlank()) {
                                Notification.Metric.FixedInt(v.value)
                            } else {
                                Notification.Metric.FixedInt(v.value, v.unit)
                            }
                            is LiveMetricValue.FloatVal -> Notification.Metric.FixedFloat(
                                v.value,
                                v.unit ?: "",
                                v.minFractionDigits,
                                v.maxFractionDigits
                            )
                            is LiveMetricValue.TextVal -> if (v.unit.isNullOrBlank()) {
                                Notification.Metric.FixedText(v.value)
                            } else {
                                Notification.Metric.FixedText(v.value, v.unit)
                            }
                            is LiveMetricValue.CountdownVal -> Notification.Metric.TimeDifference.forTimer(
                                Instant.ofEpochMilli(v.targetEpochMs),
                                if (v.chronometer) {
                                    Notification.Metric.TimeDifference.FORMAT_CHRONOMETER
                                } else {
                                    Notification.Metric.TimeDifference.FORMAT_ADAPTIVE
                                }
                            )
                            is LiveMetricValue.StopwatchVal -> Notification.Metric.TimeDifference.forStopwatch(
                                Instant.ofEpochMilli(v.startEpochMs),
                                if (v.chronometer) {
                                    Notification.Metric.TimeDifference.FORMAT_CHRONOMETER
                                } else {
                                    Notification.Metric.TimeDifference.FORMAT_ADAPTIVE
                                }
                            )
                        }
                        metricStyle.addMetric(Notification.Metric(platformVal, label))
                    }
                    val critIdx = template.criticalIndex.coerceIn(0, safeMetrics.lastIndex)
                    metricStyle.setCriticalMetric(critIdx)
                    builder.setStyle(metricStyle)
                } else {
                    val fallbackText = safeMetrics.joinToString(" · ") { m ->
                        "${m.label} ${formatMetricPlain(m.value)}"
                    }
                    builder.setContentText(fallbackText)
                }
            }
        }

        // Actions (max 3)
        val combinedActions = buildList {
            addAll(request.actions.take(LiveUpdateValidator.MAX_ACTIONS))
            if (request.includeDefaultDismissAction && size < LiveUpdateValidator.MAX_ACTIONS) {
                add(
                    LiveUpdateAction(
                        label = "Dismiss",
                        pendingIntent = createDismissPendingIntent(
                            notificationId = request.notificationId,
                            dedupKey = request.dedupKey,
                            cooldownMs = request.dismissCooldownMs
                        )
                    )
                )
            }
        }
        combinedActions.forEach { action ->
            builder.addAction(
                Notification.Action.Builder(
                    null as Icon?,
                    action.label,
                    action.pendingIntent
                ).build()
            )
        }

        return builder.build()
    }

    private fun defaultLaunchIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            REQ_DEFAULT_LAUNCH,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun createDismissPendingIntent(
        notificationId: Int,
        dedupKey: String,
        cooldownMs: Long
    ): PendingIntent {
        val intent = Intent(appContext, LiveUpdateActionReceiver::class.java).apply {
            action = LiveUpdateActionReceiver.ACTION_DISMISS
            putExtra(LiveUpdateActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(LiveUpdateActionReceiver.EXTRA_DEDUP_KEY, dedupKey)
            putExtra(LiveUpdateActionReceiver.EXTRA_COOLDOWN_MS, cooldownMs)
        }
        return PendingIntent.getBroadcast(
            appContext,
            notificationId * 10 + 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun categoryFor(module: FeatureModule): String = when (module) {
        FeatureModule.SEVERE_ALERTS -> Notification.CATEGORY_ALARM
        FeatureModule.UPCOMING, FeatureModule.BEDTIME -> Notification.CATEGORY_EVENT
        FeatureModule.FOOD_ORDERS, FeatureModule.PACKAGE_DELIVERY, FeatureModule.TRAVEL ->
            Notification.CATEGORY_PROGRESS
        else -> Notification.CATEGORY_STATUS
    }

    private fun formatMetricPlain(value: LiveMetricValue): String = when (value) {
        is LiveMetricValue.IntVal -> "${value.value}${value.unit.orEmpty()}"
        is LiveMetricValue.FloatVal -> String.format(Locale.US, "%.${value.maxFractionDigits}f%s", value.value, value.unit.orEmpty())
        is LiveMetricValue.TextVal -> "${value.value}${value.unit.orEmpty()}"
        is LiveMetricValue.CountdownVal -> "Countdown"
        is LiveMetricValue.StopwatchVal -> "Active"
    }

    companion object {
        /** First platform release with Notification.MetricStyle & SDK_INT_FULL minor-release checks. */
        private const val API_METRIC_STYLE = 37
        private const val REQ_DEFAULT_LAUNCH = 9000
        private const val TAG = "LiveUpdatePublisher"
    }
}
