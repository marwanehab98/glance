package com.liveglance.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.ui.components.FloatingExpressiveNavDock
import com.liveglance.app.ui.components.MainTab
import com.liveglance.app.ui.screens.ActivityScreen
import com.liveglance.app.ui.screens.HomeScreen
import com.liveglance.app.ui.screens.SettingsScreen
import com.liveglance.app.ui.theme.LiveGlanceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ComposeUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val readyState = SystemReadiness(
        postNotificationsGranted = true,
        promotedLiveUpdatesAllowed = true,
        notificationListenerEnabled = false,
        calendarGranted = true,
        coarseLocationGranted = true,
        bluetoothConnectGranted = true,
        exactAlarmsAllowed = true,
        advancedProtectionEnabled = true
    )

    @Test
    fun homeScreenShowsNoDefaultsAndAllCategories() {
        var clickedModule: FeatureModule? = null
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                HomeScreen(
                    settings = AppSettings(),
                    readiness = readyState,
                    activeLogs = emptyList(),
                    sportsCount = 0,
                    tickerCount = 0,
                    foodAppsCount = 0,
                    packageAppsCount = 0,
                    flightsCount = 0,
                    onHeroPillClick = {},
                    onToggleModule = { _, _ -> },
                    onOpenModuleConfig = { clickedModule = it },
                    onDismissActive = {}
                )
            }
        }

        composeRule.onNodeWithText("Glance").assertIsDisplayed()
        composeRule.onNodeWithText("Ready · 0 of 12 enabled").assertIsDisplayed()
        composeRule.onNodeWithText("Advanced Protection active · 100% compatible").assertIsDisplayed()
        composeRule.onNodeWithText("Weather").assertIsDisplayed()
        composeRule.onNodeWithText("Weather").performClick()
        assertEquals(FeatureModule.WEATHER, clickedModule)
    }

    @Test
    fun activityScreenShowsEmptyStateAndFilterChips() {
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                ActivityScreen(
                    logs = emptyList(),
                    readiness = readyState,
                    onOpenTestParser = {},
                    onSendQuickTest = {},
                    onClearLogs = {}
                )
            }
        }

        composeRule.onNodeWithText("Activity").assertIsDisplayed()
        composeRule.onNodeWithText("0 Posted").assertIsDisplayed()
        composeRule.onNodeWithText("Test parser").assertIsDisplayed()
        composeRule.onNodeWithText("No Live Updates yet").assertIsDisplayed()
    }

    @Test
    fun settingsScreenShowsAapmCompatibilityAndSelfTest() {
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                SettingsScreen(
                    settings = AppSettings(),
                    readiness = readyState,
                    onRequestPostNotifications = {},
                    onOpenPromotedSettings = {},
                    onOpenListenerSettings = {},
                    onRequestCalendar = {},
                    onRequestLocation = {},
                    onRequestBluetooth = {},
                    onOpenExactAlarmSettings = {},
                    onToggleFahrenheit = {},
                    onSetAqiThreshold = {},
                    onSetFinanceThreshold = {},
                    onSetCalendarLead = {},
                    onSetLocalBedtime = { _, _, _ -> },
                    onSetWeatherApiKey = {},
                    onSetFlightApiKey = {},
                    onSendTest = {},
                    onOpenTestParser = {}
                )
            }
        }

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Promoted Live Updates").assertIsDisplayed()
        composeRule.onNodeWithText("Android Advanced Protection").assertIsDisplayed()
        composeRule.onNodeWithText("Safe").assertIsDisplayed()
    }

    @Test
    fun bottomNavDockSwitchesTabsIncludingReturningToHome() {
        var latestTab = MainTab.HOME
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                var selectedTab by remember { mutableStateOf(MainTab.HOME) }
                FloatingExpressiveNavDock(
                    currentTab = selectedTab,
                    onSelectTab = {
                        selectedTab = it
                        latestTab = it
                    },
                    onQuickActionClick = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("Activity").performClick()
        assertEquals(MainTab.ACTIVITY, latestTab)

        composeRule.onNodeWithContentDescription("Home").performClick()
        assertEquals(MainTab.HOME, latestTab)

        composeRule.onNodeWithContentDescription("Settings").performClick()
        assertEquals(MainTab.SETTINGS, latestTab)

        composeRule.onNodeWithContentDescription("Home").performClick()
        assertEquals(MainTab.HOME, latestTab)
    }
}
