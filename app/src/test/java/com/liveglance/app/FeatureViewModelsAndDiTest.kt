package com.liveglance.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.WatchedAppCategory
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
import com.liveglance.app.ui.LocalAiViewModel
import com.liveglance.app.ui.MainViewModel
import com.liveglance.app.ui.SportsConfigViewModel
import com.liveglance.app.ui.WatchedAppsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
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
        assertTrue(factory.create(MainViewModel::class.java) is MainViewModel)
        assertTrue(factory.create(SportsConfigViewModel::class.java) is SportsConfigViewModel)
        assertTrue(factory.create(FinanceConfigViewModel::class.java) is FinanceConfigViewModel)
        assertTrue(factory.create(FlightTrackerViewModel::class.java) is FlightTrackerViewModel)
        assertTrue(factory.create(LocalAiViewModel::class.java) is LocalAiViewModel)
        assertTrue(factory.create(FlashlightViewModel::class.java) is FlashlightViewModel)

        val airlineVm = AppViewModelFactory(container, WatchedAppCategory.AIRLINE)
            .create(WatchedAppsViewModel::class.java)
        assertEquals(WatchedAppCategory.AIRLINE, airlineVm.category)
    }

    @Test
    fun workerFactoryInjectsContainerIntoEveryWorker() {
        val factory = LiveGlanceWorkerFactory(container)
        assertTrue(TestListenableWorkerBuilder<WeatherWorker>(app).setWorkerFactory(factory).build() is WeatherWorker)
        assertTrue(TestListenableWorkerBuilder<FinanceWorker>(app).setWorkerFactory(factory).build() is FinanceWorker)
        assertTrue(TestListenableWorkerBuilder<SportsScheduleWorker>(app).setWorkerFactory(factory).build() is SportsScheduleWorker)
        assertTrue(
            TestListenableWorkerBuilder<LlmModelDownloadWorker>(app).setWorkerFactory(factory).build() is LlmModelDownloadWorker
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
}
