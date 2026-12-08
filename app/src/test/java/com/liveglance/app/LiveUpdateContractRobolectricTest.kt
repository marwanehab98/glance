package com.liveglance.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.FinanceTickerEntity
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateActionReceiver
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.engine.finance.FinanceWorker
import com.liveglance.app.engine.weather.WeatherWorker
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class LiveUpdateContractRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            (context as LiveGlanceApp).startupSync?.join()
            val prefs = LiveGlanceApp.container(context).preferencesStore
            FeatureModule.entries.forEach { prefs.setModuleEnabled(it, false) }
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun all12ModulesBuildValidPromotedLiveUpdateNotifications() {
        val publisher = LiveUpdatePublisher(context, db)
        publisher.ensureChannels()
        val nm = context.getSystemService(NotificationManager::class.java)

        FeatureModule.entries.forEachIndexed { idx, module ->
            val template = when (idx % 4) {
                0 -> LiveUpdateTemplate.Metric(
                    listOf(
                        LiveMetricItem("Val1", LiveMetricValue.IntVal(42, "%")),
                        LiveMetricItem("Val2", LiveMetricValue.TextVal("OK"))
                    )
                )
                1 -> LiveUpdateTemplate.Progress(
                    body = "Step in progress",
                    progress = 60,
                    segments = listOf(ProgressSegmentSpec(50, 0xFF1A73E8.toInt()), ProgressSegmentSpec(50, 0xFF34A853.toInt()))
                )
                2 -> LiveUpdateTemplate.BigText("Summary", "Expanded details for ${context.getString(module.titleRes)}")
                else -> LiveUpdateTemplate.Standard("Standard body for ${context.getString(module.titleRes)}")
            }

            val notif = publisher.buildNotification(
                LiveUpdateRequest(
                    module = module,
                    title = "${context.getString(module.titleRes)} Live",
                    shortChipText = "12m",
                    template = template
                )
            )

            // Assert strict Android 17/18 Live Updates promotion contract
            assertTrue("${module.key}: must be ongoing", (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0)
            assertTrue(
                "${module.key}: must request promotion",
                notif.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, false)
            )
            assertTrue(
                "${module.key}: must prefer per-module smallIcon",
                notif.extras.getBoolean(Notification.EXTRA_PREFER_SMALL_ICON, false)
            )
            assertTrue("${module.key}: platform hasPromotableCharacteristics", notif.hasPromotableCharacteristics())
            assertFalse("${module.key}: must not be colorized", notif.extras.getBoolean(Notification.EXTRA_COLORIZED, false))
            assertFalse("${module.key}: must not be group summary", (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0)
            @Suppress("DEPRECATION")
            assertNull("${module.key}: must not use custom RemoteViews", notif.contentView)
            assertNotNull("${module.key}: contentTitle required", notif.extras.getCharSequence(Notification.EXTRA_TITLE))
            assertNotNull("${module.key}: contentIntent required", notif.contentIntent)

            val channel = nm.getNotificationChannel(module.channelId)
            assertNotNull("${module.key}: channel must exist", channel)
            assertTrue(
                "${module.key}: channel importance must be >= DEFAULT",
                channel.importance >= NotificationManager.IMPORTANCE_DEFAULT
            )
        }
    }

    @Test
    fun metricStyleTimeDifferenceSuppressesDuplicateHeaderChronometer() {
        val publisher = LiveUpdatePublisher(context, db)
        val started = System.currentTimeMillis()
        val notif = publisher.buildNotification(
            LiveUpdateRequest(
                module = FeatureModule.FLASHLIGHT,
                title = "Flashlight",
                whenEpochMs = started,
                usesChronometer = true,
                template = LiveUpdateTemplate.Metric(
                    listOf(LiveMetricItem("Duration", LiveMetricValue.StopwatchVal(started, chronometer = true)))
                )
            )
        )
        assertFalse(
            "Header showWhen must be false when MetricStyle renders TimeDifference",
            notif.extras.getBoolean(Notification.EXTRA_SHOW_WHEN, true)
        )
        assertFalse(
            "Header chronometer must be false when MetricStyle renders TimeDifference",
            notif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        )
    }

    @Test
    fun freshInstallHasZeroDefaultsAndRoomCrudPersists() = runBlocking {
        // Verify No Defaults policy
        assertTrue(db.sportsTeamDao().getAll().isEmpty())
        assertTrue(db.financeTickerDao().getAll().isEmpty())
        assertTrue(db.watchedAppDao().getByCategory("FOOD").isEmpty())
        assertTrue(db.trackedFlightDao().getUpcomingOrActive(0L).isEmpty())

        val prefs = LiveGlanceApp.container(context).preferencesStore
        assertTrue(prefs.currentSettings().enabledModules.isEmpty())
        assertTrue(prefs.currentSettings().dismissOriginalModules.isEmpty())
        assertEquals(7, FeatureModule.listenerDependentModules.size)
        assertFalse(FeatureModule.WEATHER.usesNotificationListener)
        assertTrue(FeatureModule.FOOD_ORDERS.usesNotificationListener)

        // Verify per-module dismiss original toggles persist independently
        prefs.setDismissOriginal(FeatureModule.FOOD_ORDERS, true)
        prefs.setDismissOriginal(FeatureModule.BEDTIME, true)
        val afterDismiss = prefs.currentSettings()
        assertTrue(afterDismiss.shouldDismissOriginal(FeatureModule.FOOD_ORDERS))
        assertTrue(afterDismiss.shouldDismissOriginal(FeatureModule.BEDTIME))
        assertFalse(afterDismiss.shouldDismissOriginal(FeatureModule.PACKAGE_DELIVERY))
        prefs.setDismissOriginal(FeatureModule.FOOD_ORDERS, false)
        assertFalse(prefs.currentSettings().shouldDismissOriginal(FeatureModule.FOOD_ORDERS))

        // Verify CRUD round-trip
        db.sportsTeamDao().upsert(SportsTeamEntity("soccer:eng.1:364", "soccer", "eng.1", "364", "Liverpool", "LIV"))
        db.financeTickerDao().upsert(FinanceTickerEntity("AAPL", "Apple Inc."))
        db.watchedAppDao().upsert(WatchedAppEntity("com.example.food", "FoodApp", "FOOD"))

        assertEquals(1, db.sportsTeamDao().getAll().size)
        assertEquals(1, db.financeTickerDao().getAll().size)
        assertEquals("FoodApp", db.watchedAppDao().findByPackage("com.example.food").firstOrNull()?.appName)
    }

    @Test
    fun notificationDeepLinkRouterPrefersSafeViewActionsAndIgnoresDestructiveActions() {
        com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter.clearForTests()
        val dismissPi = android.app.PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val trackPi = android.app.PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val actions = arrayOf(
            Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Mark as done", dismissPi).build(),
            Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Dismiss", dismissPi).build(),
            Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Track order", trackPi).build()
        )
        val picked = com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter.findSafeViewActionIntent(actions)
        assertEquals(trackPi, picked)

        val unsafeOnly = arrayOf(
            Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Cancel order", dismissPi).build(),
            Notification.Action.Builder(null as android.graphics.drawable.Icon?, "حذف", dismissPi).build()
        )
        assertEquals(null, com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter.findSafeViewActionIntent(unsafeOnly))

        com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter.registerTarget(
            "food_com.talabat",
            com.liveglance.app.core.liveupdate.DeepLinkTarget(
                contentIntent = trackPi,
                viewActionIntent = null,
                sourcePackage = "com.talabat"
            )
        )
        val resolved = com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter.resolveTarget("food_com.talabat")
        assertEquals("com.talabat", resolved?.sourcePackage)
        assertEquals(trackPi, resolved?.contentIntent)
    }

    @Test
    fun calendarAndTaskReminderChipClassificationHandlesBirthdaysEventsAndTasks() {
        val calPkg = "com.google.android.calendar"
        val tasksPkg = "com.google.android.apps.tasks"

        assertEquals(
            "B-day",
            com.liveglance.app.engine.listener.OrderPackageParser.classifyReminderChip(
                calPkg, "Ahmed's Birthday", "All day"
            )
        )
        assertEquals(
            "B-day",
            com.liveglance.app.engine.listener.OrderPackageParser.classifyReminderChip(
                calPkg, "عيد ميلاد سارة", "اليوم"
            )
        )
        assertEquals(
            "Today",
            com.liveglance.app.engine.listener.OrderPackageParser.classifyReminderChip(
                calPkg, "Public Holiday", "All day · Today"
            )
        )
        assertEquals(
            "15m",
            com.liveglance.app.engine.listener.OrderPackageParser.classifyReminderChip(
                calPkg, "Standup meeting", "Starts in 15 mins"
            )
        )
        assertEquals(
            "Event",
            com.liveglance.app.engine.listener.OrderPackageParser.classifyReminderChip(
                calPkg, "Dentist appointment", "Main clinic"
            )
        )
        assertEquals(
            "Task",
            com.liveglance.app.engine.listener.OrderPackageParser.classifyReminderChip(
                tasksPkg, "Pay electricity bill", "Due today"
            )
        )
    }

    @Test
    fun dismissActionRecordsCooldownAndBlocksRepost() = runBlocking {
        val publisher = LiveUpdatePublisher(context, db)
        val dedup = "weather_morning_2026_12_07"
        assertFalse(publisher.isDismissed(dedup))

        val now = System.currentTimeMillis()
        db.dismissedAlertDao().upsert(
            com.liveglance.app.core.data.DismissedAlertEntity(
                dedupKey = dedup,
                dismissedAtMs = now,
                expiresAtMs = now + 60_000L
            )
        )
        assertTrue(publisher.isDismissed(dedup))

        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.WEATHER,
                dedupKey = dedup,
                title = "Morning Weather",
                template = LiveUpdateTemplate.Standard("16°C")
            )
        )
        assertFalse(res.posted)
        assertTrue(res.skippedReason?.contains("Dismissed") == true)
    }

    @Test
    fun weatherAndFinanceWorkersExecuteEndToEndWithMockWebServer() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("").toString().trimEnd('/')
            val prefs = LiveGlanceApp.container(context).preferencesStore
            prefs.setModuleEnabled(FeatureModule.WEATHER, true)
            prefs.setModuleEnabled(FeatureModule.AIR_QUALITY, true)
            prefs.setModuleEnabled(FeatureModule.FINANCE, true)
            prefs.saveLastLocation(30.04, 31.23)

            // Enqueue forecast (rain incoming in 15 min) + high AQI (165)
            server.enqueue(
                MockResponse().setBody(
                    """
                    {
                      "current": {"temperature_2m": 16.0, "apparent_temperature": 15.0, "weather_code": 3, "wind_gusts_10m": 18.0, "precipitation": 0.0},
                      "minutely_15": {"time": ["t0", "t1", "t2"], "precipitation": [0.0, 1.5, 1.2]},
                      "daily": {"temperature_2m_max": [19.0], "temperature_2m_min": [11.0], "precipitation_probability_max": [80], "weather_code": [61]}
                    }
                    """.trimIndent()
                )
            )
            server.enqueue(
                MockResponse().setBody(
                    """{"current": {"us_aqi": 165, "european_aqi": 90, "pm2_5": 82.0, "pm10": 110.0, "dust": 45.0}}"""
                )
            )

            val weatherWorker = TestListenableWorkerBuilder<WeatherWorker>(context)
                .setInputData(
                    Data.Builder()
                        .putString(WeatherWorker.KEY_FORECAST_BASE_URL, base)
                        .putString(WeatherWorker.KEY_AQI_BASE_URL, base)
                        .putInt(WeatherWorker.KEY_OVERRIDE_HOUR, 14)
                        .build()
                )
                .build()
            assertEquals(ListenableWorker.Result.success(), weatherWorker.doWork())

            // FinanceWorker with 1 watched ticker moving +5%
            AppDatabase.getInstance(context).financeTickerDao().upsert(FinanceTickerEntity("AAPL", "Apple"))
            server.enqueue(
                MockResponse().setBody(
                    """{"chart":{"result":[{"meta":{"symbol":"AAPL","shortName":"Apple","currency":"USD","regularMarketPrice":210.0,"previousClose":200.0}}]}}"""
                )
            )
            val financeWorker = TestListenableWorkerBuilder<FinanceWorker>(context)
                .setInputData(Data.Builder().putString(FinanceWorker.KEY_YAHOO_BASE_URL, base).build())
                .build()
            assertEquals(ListenableWorker.Result.success(), financeWorker.doWork())

            // Grant runtime notification permission shadow and verify receiver intent structure
            val shadowApp = Shadows.shadowOf(context as android.app.Application)
            shadowApp.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            val receiver = LiveUpdateActionReceiver()
            receiver.onReceive(
                context,
                Intent(LiveUpdateActionReceiver.ACTION_DISMISS)
                    .putExtra(LiveUpdateActionReceiver.EXTRA_NOTIFICATION_ID, FeatureModule.WEATHER.baseNotificationId)
                    .putExtra(LiveUpdateActionReceiver.EXTRA_DEDUP_KEY, "test_key")
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun smallIconResOverrideAndSportsProgressCrestIconsWork() {
        val publisher = LiveUpdatePublisher(context)
        val homeCrest = com.liveglance.app.engine.sports.SportsBadgeRenderer.renderSingleCrestBitmap(
            abbr = "LIV",
            logo = null,
            clubColor = 0xFFC8102E.toInt()
        )
        val awayCrest = com.liveglance.app.engine.sports.SportsBadgeRenderer.renderSingleCrestBitmap(
            abbr = "ARS",
            logo = null,
            clubColor = 0xFF063672.toInt()
        )
        assertEquals(128, homeCrest.width)
        assertEquals(128, awayCrest.height)
        assertEquals(74, com.liveglance.app.engine.sports.SportsBadgeRenderer.estimateMatchProgress("in", "67'"))
        assertEquals(50, com.liveglance.app.engine.sports.SportsBadgeRenderer.estimateMatchProgress("in", "HT"))
        assertEquals(100, com.liveglance.app.engine.sports.SportsBadgeRenderer.estimateMatchProgress("post", "FT"))

        val rainNotif = publisher.buildNotification(
            LiveUpdateRequest(
                module = FeatureModule.WEATHER,
                title = "Rain",
                shortChipText = "16°C",
                smallIconRes = R.drawable.ic_notif_weather_rain,
                template = LiveUpdateTemplate.Metric(
                    metrics = listOf(LiveMetricItem("Temp", LiveMetricValue.IntVal(16, "°C")))
                )
            )
        )
        assertEquals(R.drawable.ic_notif_weather_rain, rainNotif.smallIcon.resId)

        val dualBadge = com.liveglance.app.engine.sports.SportsBadgeRenderer.compositeDualCrest(
            homeAbbr = "LIV",
            awayAbbr = "ARS",
            homeLogo = null,
            awayLogo = null,
            homeColor = 0xFFC8102E.toInt(),
            awayColor = 0xFF063672.toInt()
        )
        val sportsNotif = publisher.buildNotification(
            LiveUpdateRequest(
                module = FeatureModule.SPORTS,
                title = "Liverpool 2 – 1 Arsenal",
                subText = "Premier League",
                shortChipText = "2-1 67'",
                largeIcon = dualBadge,
                template = LiveUpdateTemplate.Progress(
                    body = "67' · LIV 2–1 ARS",
                    progress = 74,
                    segments = listOf(
                        ProgressSegmentSpec(50, 0xFFC8102E.toInt()),
                        ProgressSegmentSpec(50, 0xFF063672.toInt())
                    ),
                    points = listOf(ProgressPointSpec(50, 0xFFFFFFFF.toInt())),
                    startIconBitmap = homeCrest,
                    endIconBitmap = awayCrest,
                    trackerIconRes = R.drawable.ic_notif_sports
                )
            )
        )
        assertTrue(sportsNotif.hasPromotableCharacteristics())
        assertTrue(sportsNotif.getLargeIcon() != null)
        assertEquals(
            "android.app.Notification\$ProgressStyle",
            sportsNotif.extras.getString(Notification.EXTRA_TEMPLATE)
        )
    }
}
