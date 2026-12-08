package com.liveglance.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.NotificationRuleEntity
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.di.AppDispatchers
import com.liveglance.app.core.di.LiveGlanceWorkerFactory
import com.liveglance.app.engine.ai.LlmModelDownloadWorker
import com.liveglance.app.engine.finance.FinanceWorker
import com.liveglance.app.engine.sports.SportsScheduleWorker
import com.liveglance.app.engine.weather.WeatherWorker
import com.liveglance.app.ui.AppViewModelFactory
import com.liveglance.app.ui.FinanceConfigViewModel
import com.liveglance.app.ui.FlashlightViewModel
import com.liveglance.app.ui.FlightTrackerViewModel
import com.liveglance.app.ui.LearnedRulesViewModel
import com.liveglance.app.ui.LocalAiViewModel
import com.liveglance.app.ui.MainViewModel
import com.liveglance.app.ui.SportsConfigViewModel
import com.liveglance.app.ui.WatchedAppsViewModel
import com.liveglance.app.ui.model.RuleCacheSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class FeatureViewModelsAndDiTest {

    private val testDispatcher = StandardTestDispatcher()
    private val fixedNowMs = 1_800_000_000_000L
    private val hourMs = 3_600_000L
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        container = AppContainer(
            context = app,
            dispatchers = AppDispatchers(io = testDispatcher, default = testDispatcher, main = testDispatcher),
            clock = Clock.fixed(Instant.ofEpochMilli(fixedNowMs), ZoneOffset.UTC),
            db = db
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun sharedFactoryCreatesEveryScopedFeatureViewModel() {
        val factory = AppViewModelFactory(container)
        assertEquals(MainViewModel::class.java, factory.create(MainViewModel::class.java).javaClass)
        assertEquals(SportsConfigViewModel::class.java, factory.create(SportsConfigViewModel::class.java).javaClass)
        assertEquals(FinanceConfigViewModel::class.java, factory.create(FinanceConfigViewModel::class.java).javaClass)
        assertEquals(FlightTrackerViewModel::class.java, factory.create(FlightTrackerViewModel::class.java).javaClass)
        assertEquals(LocalAiViewModel::class.java, factory.create(LocalAiViewModel::class.java).javaClass)
        assertEquals(FlashlightViewModel::class.java, factory.create(FlashlightViewModel::class.java).javaClass)
        assertEquals(LearnedRulesViewModel::class.java, factory.create(LearnedRulesViewModel::class.java).javaClass)

        val airlineVm = AppViewModelFactory(container, WatchedAppCategory.AIRLINE)
            .create(WatchedAppsViewModel::class.java)
        assertEquals(WatchedAppCategory.AIRLINE, airlineVm.category)
    }

    @Test
    fun workerFactoryInjectsContainerIntoEveryWorker() {
        val factory = LiveGlanceWorkerFactory(container)
        assertEquals(WeatherWorker::class.java, TestListenableWorkerBuilder<WeatherWorker>(app).setWorkerFactory(factory).build().javaClass)
        assertEquals(FinanceWorker::class.java, TestListenableWorkerBuilder<FinanceWorker>(app).setWorkerFactory(factory).build().javaClass)
        assertEquals(SportsScheduleWorker::class.java, TestListenableWorkerBuilder<SportsScheduleWorker>(app).setWorkerFactory(factory).build().javaClass)
        assertEquals(
            LlmModelDownloadWorker::class.java,
            TestListenableWorkerBuilder<LlmModelDownloadWorker>(app).setWorkerFactory(factory).build().javaClass
        )
    }

    @Test
    fun applicationProvidesWorkManagerConfigurationBackedByContainerFactory() {
        val liveGlanceApp = app as LiveGlanceApp
        val appContainer = LiveGlanceApp.container(app)
        assertSame(appContainer, LiveGlanceApp.container(app))
        assertSame(appContainer.workerFactory, liveGlanceApp.workManagerConfiguration.workerFactory)
    }

    @Test
    fun flightTrackerUsesInjectedClockAndNormalizesInput() = runTest(testDispatcher) {
        val vm = FlightTrackerViewModel(container)
        vm.addManualFlight(" ms777 ", "cai", "", departsInHours = 2.0, durationHours = 0.5, gate = "b12")
        advanceUntilIdle()

        val stored = db.trackedFlightDao().getUpcomingOrActive(fixedNowMs).single()
        assertEquals("MS777", stored.flightNumber)
        assertEquals("CAI", stored.origin)
        assertEquals("ARR", stored.destination)
        assertEquals("B12", stored.gate)
        assertEquals(fixedNowMs + 2 * hourMs, stored.departureEpochMs)
        // Arrival is clamped to at least one hour after departure
        assertEquals(stored.departureEpochMs + hourMs, stored.arrivalEpochMs)

        vm.removeFlight(stored.id)
        advanceUntilIdle()
        assertTrue(db.trackedFlightDao().getUpcomingOrActive(fixedNowMs).isEmpty())
    }

    @Test
    fun financeConfigNormalizesSymbolsAndRemovesTickers() = runTest(testDispatcher) {
        val vm = FinanceConfigViewModel(container)
        vm.addTicker(" aapl ", "")
        vm.addTicker("   ", "Ignored")
        advanceUntilIdle()

        val tickers = db.financeTickerDao().getAll()
        assertEquals(1, tickers.size)
        assertEquals("AAPL", tickers.single().symbol)
        assertEquals("AAPL", tickers.single().displayName)

        vm.removeTicker("AAPL")
        advanceUntilIdle()
        assertTrue(db.financeTickerDao().getAll().isEmpty())
    }

    private fun learnedRule(packageName: String, category: String, body: String, hits: Long = 0) = NotificationRuleEntity(
        packageName = packageName,
        appName = "talabat",
        category = category,
        isLiveUpdate = true,
        stage = "ON_THE_WAY",
        titleTemplate = "talabat",
        bodyTemplate = body,
        hitCount = hits,
        createdAtMs = fixedNowMs
    )

    @Test
    fun unwatchingAnAppDeletesOnlyItsLearnedRulesForThatCategory() = runTest(testDispatcher) {
        db.watchedAppDao().upsert(WatchedAppEntity("com.talabat", "talabat", "FOOD"))
        db.notificationRuleDao().upsert(learnedRule("com.talabat", "FOOD", "Your order is on the way"))
        db.notificationRuleDao().upsert(learnedRule("com.talabat", "PACKAGE", "Your parcel is on the way"))
        db.notificationRuleDao().upsert(learnedRule("com.other", "FOOD", "Your order is on the way"))

        val vm = WatchedAppsViewModel(container, WatchedAppCategory.FOOD)
        vm.toggleWatchedApp("com.talabat", "talabat", currentlyWatched = true)
        advanceUntilIdle()

        assertTrue(db.watchedAppDao().findByPackage("com.talabat").isEmpty())
        assertTrue(db.notificationRuleDao().getAllForApp("com.talabat", "FOOD").isEmpty())
        assertEquals(1, db.notificationRuleDao().getAllForApp("com.talabat", "PACKAGE").size)
        assertEquals(1, db.notificationRuleDao().getAllForApp("com.other", "FOOD").size)
    }

    @Test
    fun learnedRulesViewModelMapsTogglesDeletesAndClearsRules() = runTest(testDispatcher) {
        val dao = db.notificationRuleDao()
        val keepId = dao.upsert(learnedRule("sandbox:talabat", "FOOD", "Your order is on the way", hits = 3))
        val dropId = dao.upsert(learnedRule("com.talabat", "FOOD", "Your order is being prepared", hits = 2))

        val vm = LearnedRulesViewModel(container)
        val collector = backgroundScope.launch { vm.rules.collect {} }
        val mapped = vm.rules.first { it.size == 2 }
        assertEquals(listOf(keepId, dropId), mapped.map { it.id })
        assertTrue(mapped.first().isSandbox)
        assertEquals(3L, mapped.first().hitCount)

        vm.setRuleEnabled(keepId, false)
        vm.deleteRule(dropId)
        advanceUntilIdle()
        assertFalse(vm.rules.first { it.size == 1 && !it.single().enabled }.single().enabled)
        assertTrue(dao.getEnabledForApp("sandbox:talabat", "FOOD").isEmpty())

        vm.clearAllRules()
        advanceUntilIdle()
        assertTrue(vm.rules.first { it.isEmpty() }.isEmpty())
        assertEquals("Cleared all learned rules", container.bannerBus.events.first())
        collector.cancel()
    }

    @Test
    fun localAiViewModelSummarizesRulesAndRuleCacheToggleIsPersisted() = runTest(testDispatcher) {
        val dao = db.notificationRuleDao()
        dao.upsert(learnedRule("com.talabat", "FOOD", "Your order is on the way", hits = 4))
        dao.upsert(learnedRule("com.talabat", "FOOD", "Your order is being prepared", hits = 1))

        val aiVm = LocalAiViewModel(container)
        val summaryCollector = backgroundScope.launch { aiVm.learnedRulesSummary.collect {} }
        assertEquals(RuleCacheSummary(ruleCount = 2, totalHits = 5), aiVm.learnedRulesSummary.first { it.ruleCount == 2 })
        summaryCollector.cancel()

        val rulesVm = LearnedRulesViewModel(container)
        try {
            rulesVm.setRuleCacheEnabled(false)
            assertFalse(container.preferencesStore.settingsFlow.first { !it.llmRuleCacheEnabled }.llmRuleCacheEnabled)
        } finally {
            rulesVm.setRuleCacheEnabled(true)
            assertTrue(container.preferencesStore.settingsFlow.first { it.llmRuleCacheEnabled }.llmRuleCacheEnabled)
        }
    }
}
