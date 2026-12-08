package com.liveglance.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.engine.ai.ClassificationSource
import com.liveglance.app.engine.ai.LlmClassificationResult
import com.liveglance.app.engine.device.TorchState
import com.liveglance.app.ui.components.ExpressiveSearchBar
import com.liveglance.app.ui.components.FloatingExpressiveNavDock
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.MainTab
import com.liveglance.app.ui.model.ActivityLogUi
import com.liveglance.app.ui.model.HomeModuleCounts
import com.liveglance.app.ui.model.LoadError
import com.liveglance.app.ui.model.NotificationRuleUi
import com.liveglance.app.ui.model.RuleCacheSummary
import com.liveglance.app.ui.screens.ActivityFilter
import com.liveglance.app.ui.screens.ActivityScreen
import com.liveglance.app.ui.screens.FinanceConfigScreen
import com.liveglance.app.ui.screens.FlashlightBrightnessSheetContent
import com.liveglance.app.ui.screens.FlightTrackerScreen
import com.liveglance.app.ui.screens.HomeScreen
import com.liveglance.app.ui.screens.LearnedRuleFilter
import com.liveglance.app.ui.screens.LearnedRulesScreen
import com.liveglance.app.ui.screens.LocalAiModelScreen
import com.liveglance.app.ui.screens.SettingsScreen
import com.liveglance.app.ui.screens.SportsConfigScreen
import com.liveglance.app.ui.screens.TestParserScreen
import com.liveglance.app.ui.screens.WatchedAppsScreen
import com.liveglance.app.ui.screens.filterLearnedRules
import com.liveglance.app.ui.theme.LiveGlanceTheme
import com.liveglance.app.ui.theme.glanceCardBackground
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
                    counts = HomeModuleCounts(),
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
                    searchError = LoadError.Network,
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

    private fun log(id: Long, moduleKey: String, title: String, active: Boolean) = ActivityLogUi(
        id = id,
        moduleKey = moduleKey,
        title = title,
        body = "Body $id",
        chipText = "",
        templateType = "STANDARD",
        sourceApp = "Glance",
        timestampMs = 1_700_000_000_000L + id,
        active = active,
        notificationId = 1000 + id.toInt()
    )

    @Test
    fun activityFilterMatchesCategoriesActiveStateAndUnknownModules() {
        val logs = listOf(
            log(1, FeatureModule.WEATHER.key, "Rain soon", active = true),
            log(2, FeatureModule.FINANCE.key, "AAPL moved", active = false),
            log(3, FeatureModule.FLASHLIGHT.key, "Torch on", active = true),
            log(4, "removed_module", "Legacy row", active = false)
        )
        assertEquals(logs, ActivityFilter.ALL.apply(logs))
        assertEquals(listOf(1L, 3L), ActivityFilter.ACTIVE.apply(logs).map { it.id })
        assertEquals(listOf(1L), ActivityFilter.ENVIRONMENT.apply(logs).map { it.id })
        assertEquals(listOf(2L), ActivityFilter.LIVE_TRACKING.apply(logs).map { it.id })
        assertEquals(listOf(3L), ActivityFilter.DEVICE.apply(logs).map { it.id })
        assertTrue(ActivityFilter.SCHEDULE_ORDERS.apply(logs).isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun activityScreenFilterChipsNarrowTheLogList() {
        val logs = listOf(
            log(1, FeatureModule.WEATHER.key, "Rain soon", active = true),
            log(2, FeatureModule.FINANCE.key, "AAPL moved", active = false)
        )
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                ActivityScreen(
                    logs = logs,
                    readiness = readyState,
                    onOpenTestParser = {},
                    onSendQuickTest = {},
                    onClearLogs = {}
                )
            }
        }
        composeRule.onNodeWithText("2 Posted").assertIsDisplayed()
        composeRule.onNodeWithText("Rain soon").assertIsDisplayed()
        composeRule.onNodeWithText("AAPL moved").assertIsDisplayed()

        composeRule.onNodeWithText("Live tracking").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("AAPL moved").assertIsDisplayed()
        composeRule.onNodeWithText("Rain soon").assertDoesNotExist()

        composeRule.onNodeWithText("Active").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rain soon").assertIsDisplayed()
        composeRule.onNodeWithText("AAPL moved").assertDoesNotExist()
    }

    @Test
    fun glanceIconsAreMaterialSizedNonEmptyAndRender() {
        val icons = GlanceIcons::class.java.declaredMethods
            .filter { it.name.startsWith("get") && it.returnType == ImageVector::class.java && it.parameterCount == 0 }
            .associate { it.name.removePrefix("get") to it.invoke(GlanceIcons) as ImageVector }
        assertEquals(35, icons.size)
        icons.forEach { (name, vector) ->
            assertEquals(name, 24f, vector.viewportWidth)
            assertEquals(name, 24f, vector.viewportHeight)
            assertEquals(name, 24.dp, vector.defaultWidth)
            assertTrue("$name has no paths", vector.root.size > 0)
        }
        val mirrored = icons.filterValues { it.autoMirror }.keys
        assertEquals(setOf("OpenInNew", "ReceiptLong", "ReceiptLongOutlined", "TrendingUp"), mirrored)

        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                Column {
                    icons.forEach { (name, vector) ->
                        Icon(vector, contentDescription = name, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
        icons.keys.forEach { name -> composeRule.onNodeWithContentDescription(name).assertExists() }
    }

    private fun ruleUi(
        id: Long,
        appName: String,
        category: WatchedAppCategory,
        live: Boolean,
        body: String,
        packageName: String = "com.example.${appName.lowercase()}",
        hits: Long = 0
    ) = NotificationRuleUi(
        id = id,
        packageName = packageName,
        appName = appName,
        category = category,
        isLiveUpdate = live,
        stage = when {
            !live -> "NONE"
            category == WatchedAppCategory.AIRLINE -> "BOARDING"
            else -> "ON_THE_WAY"
        },
        titleTemplate = appName,
        bodyTemplate = body,
        channelId = "order_updates",
        source = if (id % 2L == 0L) "DETERMINISTIC" else "LLM_TEMPLATE",
        modelId = "gemma-4-e2b",
        sampleTitle = appName,
        sampleBody = body.replace("{eta}", "15"),
        enabled = true,
        hitCount = hits,
        createdAtMs = 1_700_000_000_000L,
        lastMatchedAtMs = 0L
    )

    private val sampleRules = listOf(
        ruleUi(1, "Instashop", WatchedAppCategory.FOOD, live = true, body = "Courier arrives in {eta} min", packageName = "sandbox:instashop", hits = 7),
        ruleUi(2, "talabat", WatchedAppCategory.FOOD, live = false, body = "Get EGP {number} off on talabat Mart", hits = 4),
        ruleUi(3, "EgyptAir", WatchedAppCategory.AIRLINE, live = true, body = "Now boarding at Gate {gate}", hits = 1)
    )

    @Test
    fun learnedRuleFilterMatchesVerdictCategoryAndSearchText() {
        assertEquals(listOf(1L, 2L, 3L), filterLearnedRules(sampleRules, LearnedRuleFilter.ALL, "").map { it.id })
        assertEquals(listOf(1L, 3L), filterLearnedRules(sampleRules, LearnedRuleFilter.LIVE, "").map { it.id })
        assertEquals(listOf(2L), filterLearnedRules(sampleRules, LearnedRuleFilter.IGNORED, "").map { it.id })
        assertEquals(listOf(3L), filterLearnedRules(sampleRules, LearnedRuleFilter.AIRLINE, "").map { it.id })
        assertTrue(filterLearnedRules(sampleRules, LearnedRuleFilter.PACKAGE, "").isEmpty())
        assertEquals(listOf(2L), filterLearnedRules(sampleRules, LearnedRuleFilter.FOOD, "egp").map { it.id })
        assertEquals(listOf(1L), filterLearnedRules(sampleRules, LearnedRuleFilter.ALL, "sandbox:").map { it.id })
        assertEquals(listOf(3L), filterLearnedRules(sampleRules, LearnedRuleFilter.ALL, "gate").map { it.id })
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun learnedRulesScreenRendersFiltersTogglesDeletesAndClearsRules() {
        var cacheToggle: Boolean? = null
        var toggledRule: Pair<Long, Boolean>? = null
        var deletedRule: Long? = null
        var cleared = false
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                LearnedRulesScreen(
                    rules = sampleRules,
                    ruleCacheEnabled = true,
                    onToggleRuleCache = { cacheToggle = it },
                    onToggleRule = { id, enabled -> toggledRule = id to enabled },
                    onDeleteRule = { deletedRule = it },
                    onClearAll = { cleared = true },
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("3 learned rules").assertIsDisplayed()
        composeRule.onNodeWithText("12 instant matches saved AI wake-ups").assertIsDisplayed()
        composeRule.onNodeWithText("Courier arrives in {eta} min").assertIsDisplayed()
        composeRule.onNodeWithText("Sandbox").assertIsDisplayed()
        composeRule.onNodeWithText("7 hits").assertIsDisplayed()
        composeRule.onNodeWithText("1 hit").assertIsDisplayed()
        composeRule.onNodeWithText("Live update · ON_THE_WAY").assertIsDisplayed()

        // Filter chips narrow the list
        composeRule.onNodeWithText("Ignored").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Get EGP {number} off on talabat Mart").assertIsDisplayed()
        composeRule.onNodeWithText("Courier arrives in {eta} min").assertDoesNotExist()
        composeRule.onNodeWithText("All").performClick()
        composeRule.waitForIdle()

        // Search narrows the list
        composeRule.onNode(hasSetTextAction()).performTextInput("boarding")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Now boarding at Gate {gate}").assertIsDisplayed()
        composeRule.onNodeWithText("Get EGP {number} off on talabat Mart").assertDoesNotExist()
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.waitForIdle()

        // Expanding a rule reveals provenance, the per-rule switch and delete
        composeRule.onNodeWithText("Courier arrives in {eta} min").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("AI template · Model · gemma-4-e2b · Channel · order_updates").assertIsDisplayed()
        composeRule.onNodeWithText("Original · Instashop\nCourier arrives in 15 min").assertIsDisplayed()
        composeRule.onAllNodes(isToggleable())[1].performClick()
        assertEquals(1L to false, toggledRule)
        composeRule.onNodeWithContentDescription("Delete rule").performClick()
        assertEquals(1L, deletedRule)

        // Master cache switch
        composeRule.onAllNodes(isToggleable())[0].performClick()
        assertEquals(false, cacheToggle)

        // Clear all requires confirmation
        composeRule.onNodeWithText("Clear all").performClick()
        composeRule.onNodeWithText("Clear all learned rules?").assertIsDisplayed()
        composeRule.onNodeWithText("Clear").performClick()
        assertTrue(cleared)
    }

    @Test
    fun learnedRulesScreenShowsEmptyState() {
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                LearnedRulesScreen(
                    rules = emptyList(),
                    ruleCacheEnabled = false,
                    onToggleRuleCache = {},
                    onToggleRule = { _, _ -> },
                    onDeleteRule = {},
                    onClearAll = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("0 learned rules").assertIsDisplayed()
        composeRule.onNodeWithText("No learned rules yet").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun localAiModelScreenTogglesRuleCacheAndOpensLearnedRules() {
        var cacheToggle: Boolean? = null
        var openedRules = false
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                LocalAiModelScreen(
                    selectedModelId = "",
                    backendPreference = com.liveglance.app.engine.ai.LlmBackendPreference.AUTO,
                    installedModels = emptyList(),
                    downloadState = com.liveglance.app.engine.ai.LlmDownloadState.Idle,
                    engineStatus = com.liveglance.app.engine.ai.LlmEngineStatus.Unloaded,
                    onRefreshInstalled = {},
                    onDownloadPreset = {},
                    onCancelDownload = {},
                    onImportLocalFile = {},
                    onSelectModel = {},
                    onDeleteModel = {},
                    onSelectBackend = {},
                    onWarmUp = {},
                    onUnload = {},
                    onOpenSandbox = {},
                    onBack = {},
                    ruleCacheEnabled = true,
                    ruleCacheSummary = RuleCacheSummary(ruleCount = 3, totalHits = 12),
                    onToggleRuleCache = { cacheToggle = it },
                    onOpenLearnedRules = { openedRules = true }
                )
            }
        }
        composeRule.onNodeWithText("Learned rule cache").assertIsDisplayed()
        composeRule.onNodeWithText("12 instant matches without waking the AI").assertIsDisplayed()
        composeRule.onNodeWithText("Cache learned rules").performClick()
        assertEquals(false, cacheToggle)
        composeRule.onNodeWithText("Learned rules").performClick()
        assertTrue(openedRules)
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun testParserScreenShowsRuleCacheAndLlmResultsAndForcesAi() {
        var lastUseRuleCache: Boolean? = null
        val cacheHit = LlmClassificationResult(
            isLiveUpdate = true,
            stage = "ON_THE_WAY",
            etaMinutes = 8,
            flightNumber = null,
            gate = null,
            terminal = null,
            summary = "Courier on the way",
            reason = "Matched learned rule #7",
            latencyMs = 0L,
            backendUsed = "Rule cache",
            source = ClassificationSource.RULE_CACHE,
            titleTemplate = "Instashop",
            bodyTemplate = "Courier arrives in {eta} min",
            matchedRuleId = 7L
        )
        var result by mutableStateOf<LlmClassificationResult?>(cacheHit)
        composeRule.setContent {
            LiveGlanceTheme(dynamicColor = false) {
                TestParserScreen(
                    activeLlmModelName = "Gemma 4 E2B",
                    llmEngineStatus = com.liveglance.app.engine.ai.LlmEngineStatus.Unloaded,
                    llmTestResult = result,
                    isTestingLlm = false,
                    onRunLlmTest = { _, _, _, _, _, _, useRuleCache -> lastUseRuleCache = useRuleCache },
                    onOpenLocalAiModel = {},
                    onSendTest = {},
                    onBack = {},
                    ruleCacheEnabled = true
                )
            }
        }

        composeRule.onNodeWithText("Rule cache · 0 ms", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Matched cached rule").assertIsDisplayed()
        composeRule.onNodeWithText("Pattern: Instashop · Courier arrives in {eta} min").assertIsDisplayed()
        composeRule.onNodeWithText("PROMOTE · Stage=ON_THE_WAY · ETA=8m").assertIsDisplayed()

        composeRule.onNodeWithText("Classify with Gemma 4 E2B").performClick()
        assertEquals(true, lastUseRuleCache)
        composeRule.onNodeWithText("Force on-device AI").performClick()
        composeRule.onNodeWithText("Classify with Gemma 4 E2B").performClick()
        assertEquals(false, lastUseRuleCache)

        result = cacheHit.copy(
            source = ClassificationSource.LLM,
            latencyMs = 840L,
            backendUsed = "GPU",
            reason = "Active delivery",
            matchedRuleId = null,
            learnedRuleSaved = true
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("840 ms · GPU", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Saved new rule to cache").assertIsDisplayed()
        composeRule.onNodeWithText("Matched cached rule").assertDoesNotExist()
    }
}
