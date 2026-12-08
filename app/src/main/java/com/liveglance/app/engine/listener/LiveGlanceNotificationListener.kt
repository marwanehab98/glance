package com.liveglance.app.engine.listener

import com.liveglance.app.core.util.GlanceLog
import com.liveglance.app.LiveGlanceApp
import android.app.AlarmManager
import android.app.Notification
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.engine.ai.LocalLlmNotificationClassifier
import com.liveglance.app.engine.ai.NotificationClassificationInput
import com.liveglance.app.engine.device.BluetoothMonitor
import com.liveglance.app.engine.device.FlashlightController
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class LiveGlanceNotificationListener : NotificationListenerService() {

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        GlanceLog.e(TAG, "Uncaught listener coroutine exception", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val recentFingerprints = ConcurrentHashMap<String, Long>()
    private val pendingDeliveredCancelJobs = ConcurrentHashMap<Int, Job>()

    @Volatile
    private var cachedSettings: AppSettings? = null
    @Volatile
    private var cachedWatchedPackages: Set<String>? = null
    private var observerJob: Job? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        // Host Flashlight & Bluetooth battery callbacks inside the system-bound listener
        FlashlightController.register(this)
        BluetoothMonitor.registerBatteryReceiver(this)
        startStateObservers()
    }

    private fun startStateObservers() {
        observerJob?.cancel()
        observerJob = scope.launch {
            launch {
                LiveGlanceApp.container(applicationContext).preferencesStore.settingsFlow.collect { cachedSettings = it }
            }
            launch {
                LiveGlanceApp.container(applicationContext).db.watchedAppDao().observeAll().collect { list ->
                    cachedWatchedPackages = list.map { it.packageName }.toSet()
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun dismissOriginalIfEnabled(
        prefs: AppSettings,
        module: FeatureModule,
        sbn: StatusBarNotification,
        published: Boolean
    ) {
        if (!published || !prefs.shouldDismissOriginal(module)) return
        if (!sbn.isClearable) return
        runCatching { cancelNotification(sbn.key) }
    }

    private fun isRecentDuplicate(packageName: String, title: String, body: String): Boolean {
        val now = System.currentTimeMillis()
        recentFingerprints.entries.removeIf { now - it.value > DEDUP_WINDOW_MS }
        val key = "$packageName|${title.trim()}|${body.trim()}"
        val prev = recentFingerprints.put(key, now)
        return prev != null && (now - prev) < DEDUP_WINDOW_MS
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handleNotificationPosted(sbn, runCatching { currentRanking }.getOrNull())
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        handleNotificationPosted(sbn, rankingMap)
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount")
    private fun handleNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        if (sbn.packageName == packageName) return

        // Fast-path synchronous short-circuit before waking coroutines/SQLite when all listener modules are off
        val snapshotSettings = cachedSettings
        if (snapshotSettings != null) {
            val anyListenerModuleOn = FeatureModule.listenerDependentModules.any { snapshotSettings.isEnabled(it) }
            if (!anyListenerModuleOn) return
            val watchedPkgs = cachedWatchedPackages
            if (watchedPkgs != null &&
                sbn.packageName !in watchedPkgs &&
                !isKnownSystemMirrorPackage(sbn.packageName)
            ) {
                return
            }
        }

        val notif = sbn.notification ?: return

        // Drop Android group summary notifications (prevents duplicate Activity entries)
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        // Drop explicit OS promotional / social / recommendation categories before waking the LLM
        if (notif.category == Notification.CATEGORY_PROMO ||
            notif.category == Notification.CATEGORY_SOCIAL ||
            notif.category == Notification.CATEGORY_RECOMMENDATION
        ) return

        // Automatic dedup: if the source app ALREADY promotes a native Live Update, step aside
        val alreadyPromotedNative = runCatching {
            val requested = if (Build.VERSION.SDK_INT >= 37 ||
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
            ) {
                notif.isRequestPromotedOngoing
            } else {
                notif.extras?.getBoolean("android.requestPromotedOngoing", false) == true
            }
            notif.hasPromotableCharacteristics() && requested
        }.getOrDefault(false)
        if (alreadyPromotedNative) return

        val extras = notif.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val body = bigText.ifBlank { text }

        if (title.isBlank() && body.isBlank()) return
        if (isRecentDuplicate(sbn.packageName, title, body)) return

        val channelName = runCatching {
            val ranking = Ranking()
            if (rankingMap?.getRanking(sbn.key, ranking) == true) {
                ranking.channel?.name?.toString()
            } else {
                null
            }
        }.getOrNull()
        val hasBigPicture = extras.containsKey(Notification.EXTRA_PICTURE) ||
            extras.getString(Notification.EXTRA_TEMPLATE)?.contains("BigPicture", ignoreCase = true) == true
        val hasProgress = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0
        val isOngoing = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0

        scope.launch {
            val prefs = LiveGlanceApp.container(applicationContext).preferencesStore.fastCurrentSettings()
            val db = LiveGlanceApp.container(applicationContext).db
            val publisher = LiveGlanceApp.container(applicationContext).publisher

            // 1. Watched user-selected apps (#11 Food, #12 Package, #16 Airline) — supports multi-category apps
            val watchedEntries = db.watchedAppDao().findByPackage(sbn.packageName)
            for (watched in watchedEntries) {
                val input = NotificationClassificationInput(
                    category = watched.category,
                    appName = watched.appName,
                    title = title,
                    body = body,
                    channelName = channelName,
                    channelId = notif.channelId,
                    hasBigPicture = hasBigPicture,
                    hasProgress = hasProgress,
                    isOngoing = isOngoing,
                    packageName = sbn.packageName
                )
                val handled = when (watched.category) {
                    "FOOD" -> if (prefs.isEnabled(FeatureModule.FOOD_ORDERS)) {
                        val posted = handleFoodOrder(publisher, sbn, watched.appName, input)
                        dismissOriginalIfEnabled(prefs, FeatureModule.FOOD_ORDERS, sbn, posted)
                        posted
                    } else false
                    "PACKAGE" -> if (prefs.isEnabled(FeatureModule.PACKAGE_DELIVERY)) {
                        val posted = handlePackage(publisher, sbn, watched.appName, input)
                        dismissOriginalIfEnabled(prefs, FeatureModule.PACKAGE_DELIVERY, sbn, posted)
                        posted
                    } else false
                    "AIRLINE" -> if (prefs.isEnabled(FeatureModule.TRAVEL)) {
                        val posted = handleAirline(publisher, sbn, watched.appName, title, input)
                        dismissOriginalIfEnabled(prefs, FeatureModule.TRAVEL, sbn, posted)
                        posted
                    } else false
                    else -> false
                }
                if (handled) return@launch
            }

            // 2. #17 Bedtime mirror from Google Clock
            if (prefs.isEnabled(FeatureModule.BEDTIME) &&
                OrderPackageParser.isClockBedtimeNotification(sbn.packageName, title, body)
            ) {
                val posted = handleClockBedtime(publisher, sbn, title, body)
                dismissOriginalIfEnabled(prefs, FeatureModule.BEDTIME, sbn, posted)
                return@launch
            }

            // 3. #7 Pixel Weather severe alert mirror
            if (prefs.isEnabled(FeatureModule.SEVERE_ALERTS) &&
                OrderPackageParser.isPixelWeatherSevereAlert(sbn.packageName, title, body)
            ) {
                val routeIntent = NotificationDeepLinkRouter.createRoutePendingIntent(
                    context = applicationContext,
                    routeKey = "severe_${sbn.packageName}",
                    sbn = sbn
                )
                val res = publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.SEVERE_ALERTS,
                        notificationId = FeatureModule.SEVERE_ALERTS.mirroredNotificationId,
                        dedupKey = "weather_mirror_${title.hashCode()}",
                        title = title.ifBlank { "Severe weather alert" },
                        shortChipText = "Alert",
                        template = LiveUpdateTemplate.BigText(
                            summary = body.take(90),
                            expandedText = body
                        ),
                        contentIntent = routeIntent,
                        sourceApp = "Weather"
                    )
                )
                dismissOriginalIfEnabled(prefs, FeatureModule.SEVERE_ALERTS, sbn, res.posted)
                return@launch
            }

            // 4. #9 Google Tasks / Calendar event & reminder mirror
            if (prefs.isEnabled(FeatureModule.UPCOMING) &&
                OrderPackageParser.isReminderNotification(sbn.packageName, title, body)
            ) {
                val routeIntent = NotificationDeepLinkRouter.createRoutePendingIntent(
                    context = applicationContext,
                    routeKey = "reminder_${sbn.packageName}",
                    sbn = sbn
                )
                val chip = OrderPackageParser.classifyReminderChip(sbn.packageName, title, body)
                val isCalendar = sbn.packageName == "com.google.android.calendar"
                val fallbackBody = if (isCalendar) "Tap to view event" else "Tap to view reminder"
                val res = publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.UPCOMING,
                        notificationId = FeatureModule.UPCOMING.notificationIdFor(sbn.key),
                        dedupKey = "reminder_${sbn.key.hashCode()}",
                        title = title.ifBlank { if (chip == "B-day") "Birthday" else "Upcoming" },
                        shortChipText = chip,
                        template = LiveUpdateTemplate.Standard(body.ifBlank { fallbackBody }),
                        contentIntent = routeIntent,
                        sourceApp = if (isCalendar) "Calendar" else "Tasks"
                    )
                )
                dismissOriginalIfEnabled(prefs, FeatureModule.UPCOMING, sbn, res.posted)
                return@launch
            }

            // 5. #21 Companion L/R/Case earbud battery parser (e.g. Pixel Buds companion)
            if (prefs.isEnabled(FeatureModule.CONNECTED_DEVICES) &&
                (sbn.packageName.contains("bisto", true) || sbn.packageName.contains("buds", true))
            ) {
                val left = Regex("""L\s*[:·]?\s*(\d{1,3})%""").find(body)?.groupValues?.get(1)?.toIntOrNull()
                val right = Regex("""R\s*[:·]?\s*(\d{1,3})%""").find(body)?.groupValues?.get(1)?.toIntOrNull()
                val casePct = Regex("""Case\s*[:·]?\s*(\d{1,3})%""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.get(1)?.toIntOrNull()
                if (left != null || right != null || casePct != null) {
                    val routeIntent = NotificationDeepLinkRouter.createRoutePendingIntent(
                        context = applicationContext,
                        routeKey = "companion_bt_${sbn.packageName}",
                        sbn = sbn,
                        fallbackSettingsAction = Settings.ACTION_BLUETOOTH_SETTINGS
                    )
                    val posted = BluetoothMonitor.publishCompanionBatteryDetails(
                        context = applicationContext,
                        deviceName = title.ifBlank { "Earbuds" },
                        leftPct = left,
                        rightPct = right,
                        casePct = casePct,
                        contentIntent = routeIntent
                    )
                    dismissOriginalIfEnabled(prefs, FeatureModule.CONNECTED_DEVICES, sbn, posted)
                }
            }
        }
    }

    private suspend fun handleFoodOrder(
        publisher: LiveUpdatePublisher,
        sbn: StatusBarNotification,
        appName: String,
        input: NotificationClassificationInput
    ): Boolean {
        val parsed = LocalLlmNotificationClassifier.classifyFoodOrder(applicationContext, input) ?: return false
        val notifId = FeatureModule.FOOD_ORDERS.notificationIdFor(sbn.packageName)
        pendingDeliveredCancelJobs.remove(notifId)?.cancel()
        val segments = listOf(
            ProgressSegmentSpec(25, 0xFF4C5CEB.toInt()),
            ProgressSegmentSpec(25, 0xFF2979FF.toInt()),
            ProgressSegmentSpec(25, 0xFF00BFA5.toInt()),
            ProgressSegmentSpec(25, 0xFF34A853.toInt())
        )
        val points = listOf(
            ProgressPointSpec(25, 0xFF4C5CEB.toInt()),
            ProgressPointSpec(50, 0xFF2979FF.toInt()),
            ProgressPointSpec(75, 0xFF00BFA5.toInt())
        )
        val chip = if (parsed.etaMinutes != null && parsed.stage != FoodStage.DELIVERED) {
            "${parsed.etaMinutes}m"
        } else {
            parsed.stage.chipFallback
        }

        val routeIntent = NotificationDeepLinkRouter.createRoutePendingIntent(
            context = applicationContext,
            routeKey = "food_${sbn.packageName}",
            sbn = sbn
        )
        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.FOOD_ORDERS,
                notificationId = notifId,
                dedupKey = "food_${sbn.packageName}_${parsed.stage.name}",
                title = "$appName · ${parsed.stage.label}",
                shortChipText = chip,
                whenEpochMs = parsed.etaEpochMs,
                template = LiveUpdateTemplate.Progress(
                    body = parsed.summary,
                    progress = parsed.stage.progress,
                    segments = segments,
                    points = points
                ),
                contentIntent = routeIntent,
                sourceApp = appName
            ),
            bypassDismissCheck = true
        )

        if (parsed.stage == FoodStage.DELIVERED && res.posted) {
            val job = scope.launch {
                delay(5 * 60_000L)
                publisher.cancel(notifId)
                pendingDeliveredCancelJobs.remove(notifId)
            }
            pendingDeliveredCancelJobs.put(notifId, job)?.cancel()
        }
        return res.posted
    }

    private suspend fun handlePackage(
        publisher: LiveUpdatePublisher,
        sbn: StatusBarNotification,
        appName: String,
        input: NotificationClassificationInput
    ): Boolean {
        val parsed = LocalLlmNotificationClassifier.classifyPackageUpdate(applicationContext, input) ?: return false
        val notifId = FeatureModule.PACKAGE_DELIVERY.notificationIdFor(sbn.packageName)
        val segments = listOf(
            ProgressSegmentSpec(34, 0xFF4C5CEB.toInt()),
            ProgressSegmentSpec(33, 0xFF2979FF.toInt()),
            ProgressSegmentSpec(33, 0xFF34A853.toInt())
        )

        val routeIntent = NotificationDeepLinkRouter.createRoutePendingIntent(
            context = applicationContext,
            routeKey = "pkg_${sbn.packageName}",
            sbn = sbn
        )
        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.PACKAGE_DELIVERY,
                notificationId = notifId,
                dedupKey = "pkg_${sbn.packageName}_${parsed.stage.name}",
                title = "$appName · ${parsed.stage.label}",
                shortChipText = parsed.stage.chip,
                template = LiveUpdateTemplate.Progress(
                    body = parsed.summary,
                    progress = parsed.stage.progress,
                    segments = segments,
                    points = listOf(ProgressPointSpec(34, 0xFF4C5CEB.toInt()), ProgressPointSpec(67, 0xFF2979FF.toInt()))
                ),
                contentIntent = routeIntent,
                sourceApp = appName
            ),
            bypassDismissCheck = true
        )
        return res.posted
    }

    private suspend fun handleAirline(
        publisher: LiveUpdatePublisher,
        sbn: StatusBarNotification,
        appName: String,
        fallbackTitle: String,
        input: NotificationClassificationInput
    ): Boolean {
        val parsed = LocalLlmNotificationClassifier.classifyAirlineAlert(applicationContext, input) ?: return false
        val metrics = buildList {
            parsed.gate?.let { add(LiveMetricItem("Gate", LiveMetricValue.TextVal(it))) }
            parsed.terminal?.let { add(LiveMetricItem("Term", LiveMetricValue.TextVal(it))) }
            add(LiveMetricItem("Status", LiveMetricValue.TextVal(parsed.status)))
        }.take(3)

        val chip = parsed.gate?.let { "G $it" } ?: parsed.flightNumber ?: "Flight"
        val routeIntent = NotificationDeepLinkRouter.createRoutePendingIntent(
            context = applicationContext,
            routeKey = "airline_${sbn.packageName}",
            sbn = sbn
        )
        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.TRAVEL,
                notificationId = FeatureModule.TRAVEL.mirroredNotificationId,
                dedupKey = "airline_${parsed.flightNumber ?: sbn.packageName}_${parsed.status}",
                title = listOfNotNull(parsed.flightNumber, parsed.status).joinToString(" · ").ifBlank { fallbackTitle },
                subText = appName,
                shortChipText = chip,
                template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                contentIntent = routeIntent,
                sourceApp = appName
            ),
            bypassDismissCheck = true
        )
        return res.posted
    }

    private suspend fun handleClockBedtime(
        publisher: LiveUpdatePublisher,
        sbn: StatusBarNotification,
        title: String,
        body: String
    ): Boolean {
        val am = getSystemService(AlarmManager::class.java)
        val nextAlarmMs = am?.nextAlarmClock?.triggerTime
        val alarmLabel = nextAlarmMs?.let {
            DateFormat.getTimeFormat(applicationContext).format(Date(it))
        }
        val etaMin = OrderPackageParser.extractEtaMinutes("$title $body") ?: 25
        val targetMs = System.currentTimeMillis() + etaMin * 60_000L

        val metrics = buildList {
            add(LiveMetricItem("Bedtime", LiveMetricValue.CountdownVal(targetMs, chronometer = false)))
            if (alarmLabel != null) {
                add(LiveMetricItem("Alarm", LiveMetricValue.TextVal(alarmLabel)))
            }
        }

        val routeIntent = NotificationDeepLinkRouter.createRoutePendingIntent(
            context = applicationContext,
            routeKey = "bedtime_${sbn.packageName}",
            sbn = sbn
        )
        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.BEDTIME,
                notificationId = FeatureModule.BEDTIME.mirroredNotificationId,
                dedupKey = "bedtime_${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())}",
                title = "Upcoming bedtime",
                shortChipText = "${etaMin}m",
                whenEpochMs = targetMs,
                template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                contentIntent = routeIntent,
                sourceApp = "Clock"
            )
        )
        return res.posted
    }

    private fun isKnownSystemMirrorPackage(pkg: String): Boolean =
        pkg == "com.google.android.deskclock" ||
            pkg == "com.google.android.calendar" ||
            pkg == "com.google.android.apps.tasks" ||
            pkg == "com.google.android.googlequicksearchbox" ||
            pkg.contains("weather", ignoreCase = true) ||
            pkg.contains("bisto", ignoreCase = true) ||
            pkg.contains("buds", ignoreCase = true)

    companion object {
        private const val DEDUP_WINDOW_MS = 30_000L
        private const val TAG = "LiveGlanceNotifListener"
    }
}
