package com.liveglance.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.engine.device.TorchState
import com.liveglance.app.ui.components.ExpressiveSearchBar
import com.liveglance.app.ui.components.FloatingExpressiveNavDock
import com.liveglance.app.ui.components.MainTab
import com.liveglance.app.ui.screens.ActivityScreen
import com.liveglance.app.ui.screens.FinanceConfigScreen
import com.liveglance.app.ui.screens.FlashlightBrightnessSheetContent
import com.liveglance.app.ui.screens.FlightTrackerScreen
import com.liveglance.app.ui.screens.HomeScreen
import com.liveglance.app.ui.screens.LocalAiModelScreen
import com.liveglance.app.ui.screens.SettingsScreen
import com.liveglance.app.ui.screens.SportsConfigScreen
import com.liveglance.app.ui.screens.TestParserScreen
import com.liveglance.app.ui.screens.WatchedAppsScreen
import com.liveglance.app.ui.theme.LiveGlanceTheme
import com.liveglance.app.ui.theme.glanceCardBackground
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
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
                    activeLlmModelName = null,
                    llmDownloadState = com.liveglance.app.engine.ai.LlmDownloadState.Idle,
                    onOpenLocalAiModel = {},
                    onRequestPostNotifications = {},
                    onOpenPromotedSettings = {},
                    onOpenListenerSettings = {},
                    onRequestCalendar = {},
                    onRequestLocation = {},
                    onRequestBluetooth = {},
                    onOpenExactAlarmSettings = {},
                    onToggleDismissOriginal = { _, _ -> },
                    onToggleFahrenheit = {},
                    onSetAqiThreshold = {},
                    onSetFinanceThreshold = {},
                    onSetCalendarLead = {},
                    onSetLocalBedtime = { _, _, _ -> },
                    onSetWeatherApiKey = {},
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

    @Test
    fun flashlightBrightnessSheetAppliesPresetsAndStepsCleanly() {
        assertEquals(100, TorchState.levelToPercent(45, 45))
        assertEquals(2, TorchState.levelToPercent(1, 45))
        assertEquals(23, TorchState.percentToLevel(50, 45))
        assertEquals(36, TorchState.stepLevel(45, 45, -1))
        assertEquals(1, TorchState.stepLevel(3, 45, -1))
        assertEquals(45, TorchState.stepLevel(40, 45, +1))

        var appliedLevel = -1
        var toggled = false
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                FlashlightBrightnessSheetContent(
                    torchState = TorchState(isOn = true, currentLevel = 45, maxLevel = 45, defaultLevel = 25),
                    onTogglePower = { toggled = true },
                    onSetLevel = { level, _ -> appliedLevel = level }
                )
            }
        }

        composeRule.onNodeWithText("100%").assertIsDisplayed()
        composeRule.onNodeWithText("Level 45 of 45").assertIsDisplayed()
        composeRule.onNodeWithText("50%").performClick()
        assertEquals(23, appliedLevel)

        composeRule.onNodeWithText("Min").performClick()
        assertEquals(1, appliedLevel)

        composeRule.onNodeWithText("Turn off flashlight").performClick()
        assertEquals(true, toggled)
    }

    @Test
    fun detailScreensRenderErrorsRetryAndValidationCleanly() {
        var retriedSports = false
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                SportsConfigScreen(
                    followedTeams = emptyList(),
                    teamSearchResults = emptyList(),
                    leagueTeams = emptyList(),
                    isSearching = false,
                    searchError = "Network timeout",
                    onSearchTeams = { retriedSports = true },
                    onClearSearch = {},
                    onAddSearchTeam = {},
                    onSelectLeague = {},
                    onAddTeam = { _, _ -> },
                    onRemoveTeam = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Search failed").assertIsDisplayed()
        composeRule.onNodeWithText("No teams selected").assertIsDisplayed()
        // Clicking error row doesn't crash even with empty query
        composeRule.onNodeWithText("Search failed").performClick()
        assertEquals(false, retriedSports)
    }

    @Test
    fun localAiModelScreenDismissesDownloadError() {
        var dismissed = false
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                LocalAiModelScreen(
                    selectedModelId = "",
                    backendPreference = com.liveglance.app.engine.ai.LlmBackendPreference.AUTO,
                    installedModels = emptyList(),
                    downloadState = com.liveglance.app.engine.ai.LlmDownloadState.Error("SHA-256 mismatch"),
                    engineStatus = com.liveglance.app.engine.ai.LlmEngineStatus.Unloaded,
                    onRefreshInstalled = {},
                    onDownloadPreset = {},
                    onCancelDownload = {},
                    onDismissDownloadError = { dismissed = true },
                    onImportLocalFile = {},
                    onSelectModel = {},
                    onDeleteModel = {},
                    onSelectBackend = {},
                    onWarmUp = {},
                    onUnload = {},
                    onOpenSandbox = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("SHA-256 mismatch").assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").performClick()
        assertEquals(true, dismissed)
    }

    @Test
    fun liveGlanceThemePropagatesDarkThemeToCardBackground() {
        var darkCard: Color? = null
        var darkExpected: Color? = null
        composeRule.setContent {
            LiveGlanceTheme(darkTheme = true, dynamicColor = false) {
                darkCard = glanceCardBackground()
                darkExpected = MaterialTheme.colorScheme.surfaceContainerHigh
            }
        }
        assertEquals(darkExpected, darkCard)
    }

    @Test
    fun expressiveSearchBarPropagatesClearingBackToEmptyQuery() {
        var parentQuery = ""
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                var query by remember { mutableStateOf("") }
                ExpressiveSearchBar(
                    query = query,
                    onQueryChange = {
                        query = it
                        parentQuery = it
                    },
                    placeholder = "Search ticker"
                )
            }
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("AAPL")
        composeRule.waitForIdle()
        assertEquals("AAPL", parentQuery)

        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.waitForIdle()
        assertEquals("", parentQuery)
    }
}
