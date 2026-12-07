package com.liveglance.app.engine.listener

import android.app.AlarmManager
import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.engine.device.BluetoothMonitor
import com.liveglance.app.engine.device.FlashlightController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LiveGlanceNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        // Host Flashlight & Bluetooth battery callbacks inside the system-bound listener
        FlashlightController.register(this)
        BluetoothMonitor.registerBatteryReceiver(this)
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

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val notif = sbn.notification ?: return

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

        scope.launch {
            val prefs = PreferencesStore(applicationContext).currentSettings()
            val db = AppDatabase.getInstance(applicationContext)
            val publisher = LiveUpdatePublisher(applicationContext, db)

            // 1. Watched user-selected apps (#11 Food, #12 Package, #16 Airline)
            val watched = db.watchedAppDao().findByPackage(sbn.packageName)
            if (watched != null) {
                when (watched.category) {
                    "FOOD" -> if (prefs.isEnabled(FeatureModule.FOOD_ORDERS)) {
                        val posted = handleFoodOrder(publisher, sbn, watched.appName, title, body)
                        dismissOriginalIfEnabled(prefs, FeatureModule.FOOD_ORDERS, sbn, posted)
                        return@launch
                    }
                    "PACKAGE" -> if (prefs.isEnabled(FeatureModule.PACKAGE_DELIVERY)) {
                        val posted = handlePackage(publisher, sbn, watched.appName, title, body)
                        dismissOriginalIfEnabled(prefs, FeatureModule.PACKAGE_DELIVERY, sbn, posted)
                        return@launch
                    }
                    "AIRLINE" -> if (prefs.isEnabled(FeatureModule.TRAVEL)) {
                        val posted = handleAirline(publisher, sbn, watched.appName, title, body)
                        dismissOriginalIfEnabled(prefs, FeatureModule.TRAVEL, sbn, posted)
                        return@launch
                    }
                }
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
                val res = publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.SEVERE_ALERTS,
                        dedupKey = "weather_mirror_${title.hashCode()}",
                        title = title.ifBlank { "Severe weather alert" },
                        shortChipText = "Alert",
                        template = LiveUpdateTemplate.BigText(
                            summary = body.take(90),
                            expandedText = body
                        ),
                        contentIntent = notif.contentIntent,
                        sourceApp = sbn.packageName
                    )
                )
                dismissOriginalIfEnabled(prefs, FeatureModule.SEVERE_ALERTS, sbn, res.posted)
                return@launch
            }

            // 4. #9 Google Tasks / Calendar reminder mirror
            if (prefs.isEnabled(FeatureModule.UPCOMING) &&
                OrderPackageParser.isReminderNotification(sbn.packageName, title, body)
            ) {
                val res = publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.UPCOMING,
                        notificationId = FeatureModule.UPCOMING.baseNotificationId + 2,
                        dedupKey = "reminder_${sbn.key.hashCode()}",
                        title = title.ifBlank { "Reminder" },
                        shortChipText = "Task",
                        template = LiveUpdateTemplate.Standard(body.ifBlank { "Tap to view reminder" }),
                        contentIntent = notif.contentIntent,
                        sourceApp = sbn.packageName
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
                    val posted = BluetoothMonitor.publishCompanionBatteryDetails(
                        context = applicationContext,
                        deviceName = title.ifBlank { "Earbuds" },
                        leftPct = left,
                        rightPct = right,
                        casePct = casePct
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
        title: String,
        body: String
    ): Boolean {
        val parsed = OrderPackageParser.parseFoodOrder(title, body) ?: return false
        val notifId = FeatureModule.FOOD_ORDERS.baseNotificationId + (sbn.packageName.hashCode() and 0x1F)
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
                contentIntent = sbn.notification.contentIntent,
                sourceApp = appName
            ),
            bypassDismissCheck = true
        )

        if (parsed.stage == FoodStage.DELIVERED && res.posted) {
            scope.launch {
                delay(5 * 60_000L)
                publisher.cancel(notifId)
            }
        }
        return res.posted
    }

    private suspend fun handlePackage(
        publisher: LiveUpdatePublisher,
        sbn: StatusBarNotification,
        appName: String,
        title: String,
        body: String
    ): Boolean {
        val parsed = OrderPackageParser.parsePackageUpdate(title, body) ?: return false
        val notifId = FeatureModule.PACKAGE_DELIVERY.baseNotificationId + (sbn.packageName.hashCode() and 0x1F)
        val segments = listOf(
            ProgressSegmentSpec(34, 0xFF4C5CEB.toInt()),
            ProgressSegmentSpec(33, 0xFF2979FF.toInt()),
            ProgressSegmentSpec(33, 0xFF34A853.toInt())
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
                contentIntent = sbn.notification.contentIntent,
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
        title: String,
        body: String
    ): Boolean {
        val parsed = OrderPackageParser.parseAirlineAlert(title, body) ?: return false
        val metrics = buildList {
            parsed.gate?.let { add(LiveMetricItem("Gate", LiveMetricValue.TextVal(it))) }
            parsed.terminal?.let { add(LiveMetricItem("Term", LiveMetricValue.TextVal(it))) }
            add(LiveMetricItem("Status", LiveMetricValue.TextVal(parsed.status)))
        }.take(3)

        val chip = parsed.gate?.let { "G $it" } ?: parsed.flightNumber ?: "Flight"
        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.TRAVEL,
                dedupKey = "airline_${parsed.flightNumber ?: sbn.packageName}_${parsed.status}",
                title = listOfNotNull(parsed.flightNumber, parsed.status).joinToString(" · ").ifBlank { title },
                subText = appName,
                shortChipText = chip,
                template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                contentIntent = sbn.notification.contentIntent,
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
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it))
        }
        val etaMin = OrderPackageParser.extractEtaMinutes("$title $body") ?: 25
        val targetMs = System.currentTimeMillis() + etaMin * 60_000L

        val metrics = buildList {
            add(LiveMetricItem("Bedtime", LiveMetricValue.CountdownVal(targetMs, chronometer = false)))
            if (alarmLabel != null) {
                add(LiveMetricItem("Alarm", LiveMetricValue.TextVal(alarmLabel)))
            }
        }

        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.BEDTIME,
                dedupKey = "bedtime_${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())}",
                title = "Upcoming bedtime",
                shortChipText = "${etaMin}m",
                whenEpochMs = targetMs,
                template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                contentIntent = sbn.notification.contentIntent,
                sourceApp = "Clock"
            )
        )
        return res.posted
    }
}
