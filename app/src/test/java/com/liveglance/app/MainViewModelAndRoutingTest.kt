package com.liveglance.app

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.di.AppDispatchers
import com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter
import com.liveglance.app.engine.sports.EspnClient
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.ui.MainViewModel
import com.liveglance.app.ui.SportsConfigViewModel
import com.liveglance.app.ui.WatchedAppsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class MainViewModelAndRoutingTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun featureViewModelsMigrateSoccerTeamsIsolateCategoriesAndDeliverRepeatedBanners() = runTest(testDispatcher) {
        // Seed duplicate legacy per-league soccer rows
        db.sportsTeamDao().upsert(SportsTeamEntity("soccer:eng.1:364", "soccer", "eng.1", "364", "Liverpool", "LIV"))
        db.sportsTeamDao().upsert(SportsTeamEntity("soccer:uefa.champions:364", "soccer", "uefa.champions", "364", "Liverpool", "LIV"))

        val container = AppContainer(
            context = app,
            dispatchers = AppDispatchers(io = testDispatcher, default = testDispatcher, main = testDispatcher),
            db = db
        )
        SportsConfigViewModel(container)
        advanceUntilIdle()

        val teams = db.sportsTeamDao().getAll()
        assertEquals(1, teams.size)
        assertEquals("soccer:${EspnClient.ALL_COMPETITIONS_LEAGUE}:364", teams.first().id)

        // Channel-backed AppBannerBus must deliver repeated identical messages without dropping the second
        val vm = MainViewModel(container)
        val collected = async { vm.bannerEvents.take(2).toList() }
        vm.emitBanner("Refreshing active modules…")
        vm.emitBanner("Refreshing active modules…")
        advanceUntilIdle()
        assertEquals(listOf("Refreshing active modules…", "Refreshing active modules…"), collected.await())

        // Per-category watched app toggle must keep categories isolated
        val foodVm = WatchedAppsViewModel(container, WatchedAppCategory.FOOD)
        val packageVm = WatchedAppsViewModel(container, WatchedAppCategory.PACKAGE)
        foodVm.toggleWatchedApp("com.uber", "Uber", currentlyWatched = false)
        packageVm.toggleWatchedApp("com.uber", "Uber", currentlyWatched = false)
        advanceUntilIdle()
        assertEquals(2, db.watchedAppDao().findByPackage("com.uber").size)

        foodVm.toggleWatchedApp("com.uber", "Uber", currentlyWatched = true)
        advanceUntilIdle()
        val remaining = db.watchedAppDao().findByPackage("com.uber")
        assertEquals(1, remaining.size)
        assertEquals("PACKAGE", remaining.first().category)
    }

    @Test
    fun notificationRouteActivityFallsBackToSettingsAndMainActivity() {
        NotificationDeepLinkRouter.clearForTests()
        val fallbackIntent = Intent(app, NotificationRouteActivity::class.java).apply {
            putExtra(NotificationRouteActivity.EXTRA_ROUTE_KEY, "missing_key")
            putExtra(NotificationRouteActivity.EXTRA_FALLBACK_ACTION, Settings.ACTION_BLUETOOTH_SETTINGS)
        }
        val controller = Robolectric.buildActivity(NotificationRouteActivity::class.java, fallbackIntent).create()
        val started = Shadows.shadowOf(controller.get()).nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.ACTION_BLUETOOTH_SETTINGS, started.action)

        val mainFallbackIntent = Intent(app, NotificationRouteActivity::class.java).apply {
            putExtra(NotificationRouteActivity.EXTRA_ROUTE_KEY, "missing_key_2")
        }
        val controller2 = Robolectric.buildActivity(NotificationRouteActivity::class.java, mainFallbackIntent).create()
        val started2 = Shadows.shadowOf(controller2.get()).nextStartedActivity
        assertNotNull(started2)
        assertEquals(MainActivity::class.java.name, started2.component?.className)
    }
}
