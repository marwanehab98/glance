package com.liveglance.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.R
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.core.liveupdate.SystemStatusHelper
import com.liveglance.app.core.util.logOnFailure
import com.liveglance.app.engine.EngineScheduler
import com.liveglance.app.engine.ai.LlmDownloadState
import com.liveglance.app.engine.ai.LocalLlmModelManager
import com.liveglance.app.engine.sports.MatchSnapshot
import com.liveglance.app.engine.sports.SportsBadgeRenderer
import com.liveglance.app.ui.model.ActivityLogUi
import com.liveglance.app.ui.model.HomeModuleCounts
import com.liveglance.app.ui.model.toUi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class TestUpdateStyle {
    METRIC,
    PROGRESS,
    SPORTS,
    CHRONO,
    BIG_TEXT
}

/**
 * Activity-scoped shell ViewModel for the Home / Activity / Settings tabs and the quick-actions
 * sheet. Feature configuration screens own their own NavBackStackEntry-scoped ViewModels.
 */
@Suppress("TooManyFunctions")
class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val appContext = container.appContext
    private val dispatchers = container.dispatchers
    private val prefs = container.preferencesStore
    private val db = container.db
    private val publisher = container.publisher

    val settings: StateFlow<AppSettings> = prefs.settingsFlow
        .stateIn(viewModelScope, WhileUiSubscribed, AppSettings())

    val activityLogs: StateFlow<List<ActivityLogUi>> = db.activityLogDao().observeRecent()
        .map { rows -> rows.map { it.toUi() } }
        .stateIn(viewModelScope, WhileUiSubscribed, emptyList())

    val activeLogs: StateFlow<List<ActivityLogUi>> = db.activityLogDao().observeActive()
        .map { rows -> rows.map { it.toUi() } }
        .stateIn(viewModelScope, WhileUiSubscribed, emptyList())

    val moduleCounts: StateFlow<HomeModuleCounts> = combine(
        db.sportsTeamDao().observeAll(),
        db.financeTickerDao().observeAll(),
        db.watchedAppDao().observeAll(),
        db.trackedFlightDao().observeAll()
    ) { teams, tickers, watched, flights ->
        HomeModuleCounts(
            sports = teams.size,
            tickers = tickers.size,
            foodApps = watched.count { it.category == WatchedAppCategory.FOOD.key },
            packageApps = watched.count { it.category == WatchedAppCategory.PACKAGE.key },
            flights = flights.size
        )
    }.stateIn(viewModelScope, WhileUiSubscribed, HomeModuleCounts())

    val activeLlmModelName: StateFlow<String?> = activeLlmModelNameFlow(container)
        .stateIn(viewModelScope, WhileUiSubscribed, null)

    val llmDownloadState: StateFlow<LlmDownloadState> = LocalLlmModelManager.downloadState

    private val _readiness = MutableStateFlow(
        SystemReadiness(
            postNotificationsGranted = false,
            promotedLiveUpdatesAllowed = false,
            notificationListenerEnabled = false,
            calendarGranted = false,
            coarseLocationGranted = false,
            bluetoothConnectGranted = false,
            exactAlarmsAllowed = true,
            advancedProtectionEnabled = false
        )
    )
    val readiness: StateFlow<SystemReadiness> = _readiness.asStateFlow()

    /** One-shot snackbar messages from this and every NavBackStackEntry-scoped ViewModel. */
    val bannerEvents: Flow<String> = container.bannerBus.events

    init {
        refreshReadiness()
        viewModelScope.launch(dispatchers.io) {
            LocalLlmModelManager.refreshInstalled(appContext)
        }
    }

    internal fun emitBanner(message: String) = container.bannerBus.emit(message)

    fun refreshReadiness() {
        viewModelScope.launch(dispatchers.io) {
            _readiness.value = SystemStatusHelper.checkReadiness(appContext)
        }
    }

    fun toggleModule(module: FeatureModule, enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            prefs.setModuleEnabled(module, enabled)
            EngineScheduler.syncAllSchedules(appContext, allowForegroundServiceStart = true, container = container)
        }
    }

    fun refreshAllEngines() {
        EngineScheduler.triggerImmediateRefresh(appContext)
        emitBanner(appContext.getString(R.string.banner_refreshing_modules))
    }

    fun dismissActiveNotification(notificationId: Int) {
        viewModelScope.launch(dispatchers.io) {
            publisher.cancel(notificationId)
        }
    }

    fun clearActivityLogs() {
        viewModelScope.launch(dispatchers.io) {
            db.activityLogDao().clearAll()
        }
    }

    // Settings mutators
    fun setDismissOriginal(module: FeatureModule, dismiss: Boolean) {
        viewModelScope.launch(dispatchers.io) { prefs.setDismissOriginal(module, dismiss) }
    }

    fun setUseFahrenheit(v: Boolean) {
        viewModelScope.launch(dispatchers.io) { prefs.setUseFahrenheit(v) }
    }

    fun setAqiThreshold(v: Int) {
        viewModelScope.launch(dispatchers.io) { prefs.setAqiThreshold(v) }
    }

    fun setFinanceThreshold(v: Double) {
        viewModelScope.launch(dispatchers.io) { prefs.setFinanceThreshold(v) }
    }

    fun setCalendarLeadMinutes(v: Int) {
        viewModelScope.launch(dispatchers.io) { prefs.setCalendarLeadMinutes(v) }
    }

    fun setLocalBedtime(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch(dispatchers.io) {
            prefs.setLocalBedtime(enabled, hour, minute)
            EngineScheduler.syncAllSchedules(appContext, container = container)
        }
    }

    fun setWeatherApiKey(key: String) {
        viewModelScope.launch(dispatchers.io) { prefs.setWeatherApiKey(key) }
    }

    // Built-in Live Updates Self-Test Playground
    fun sendTestLiveUpdate(style: TestUpdateStyle) {
        viewModelScope.launch(dispatchers.io) {
            val result = publisher.publish(buildTestRequest(style, container.clock.millis()), bypassDismissCheck = true)
            emitBanner(
                if (result.posted) {
                    appContext.getString(
                        R.string.banner_test_posted,
                        style.name,
                        result.promotableCharacteristics.toString(),
                        result.systemAllowsPromotion.toString()
                    )
                } else {
                    appContext.getString(R.string.banner_test_skipped, result.skippedReason.orEmpty())
                }
            )
        }
    }

    @Suppress("LongMethod", "MagicNumber")
    private fun buildTestRequest(style: TestUpdateStyle, now: Long): LiveUpdateRequest = when (style) {
        TestUpdateStyle.METRIC -> LiveUpdateRequest(
            module = FeatureModule.WEATHER,
            notificationId = 9901,
            dedupKey = "test_metric",
            title = "Rain",
            shortChipText = "16°C",
            smallIconRes = R.drawable.ic_notif_weather_rain,
            template = LiveUpdateTemplate.Metric(
                metrics = listOf(
                    LiveMetricItem("Temp", LiveMetricValue.IntVal(16, "°C")),
                    LiveMetricItem("Feels", LiveMetricValue.IntVal(14, "°C")),
                    LiveMetricItem("Rain", LiveMetricValue.IntVal(65, "%"))
                ),
                criticalIndex = 0
            )
        )

        TestUpdateStyle.SPORTS -> buildSampleSportsRequest(now)

        TestUpdateStyle.PROGRESS -> LiveUpdateRequest(
            module = FeatureModule.FOOD_ORDERS,
            notificationId = 9902,
            dedupKey = "test_progress",
            title = "Order on the way · 12 min",
            shortChipText = "12m",
            whenEpochMs = now + 12 * 60_000L,
            template = LiveUpdateTemplate.Progress(
                body = "Courier picked up your order and is heading to you",
                progress = 72,
                segments = listOf(
                    ProgressSegmentSpec(25, 0xFF4C5CEB.toInt()),
                    ProgressSegmentSpec(25, 0xFF2979FF.toInt()),
                    ProgressSegmentSpec(25, 0xFF00BFA5.toInt()),
                    ProgressSegmentSpec(25, 0xFF34A853.toInt())
                ),
                points = listOf(
                    ProgressPointSpec(25, 0xFF4C5CEB.toInt()),
                    ProgressPointSpec(50, 0xFF2979FF.toInt()),
                    ProgressPointSpec(75, 0xFF00BFA5.toInt())
                )
            )
        )

        TestUpdateStyle.CHRONO -> LiveUpdateRequest(
            module = FeatureModule.FLASHLIGHT,
            notificationId = 9903,
            dedupKey = "test_chrono",
            title = "Countdown",
            whenEpochMs = now + 5 * 60_000L,
            usesChronometer = true,
            chronometerCountDown = true,
            template = LiveUpdateTemplate.Metric(
                metrics = listOf(
                    LiveMetricItem("5m Timer", LiveMetricValue.CountdownVal(now + 5 * 60_000L, chronometer = true))
                ),
                criticalIndex = 0
            )
        )

        TestUpdateStyle.BIG_TEXT -> LiveUpdateRequest(
            module = FeatureModule.SEVERE_ALERTS,
            notificationId = 9904,
            dedupKey = "test_bigtext",
            title = "Thunderstorm warning",
            shortChipText = "Storm",
            smallIconRes = R.drawable.ic_notif_weather_storm,
            template = LiveUpdateTemplate.BigText(
                summary = "Promoted BigText Live Update verification",
                expandedText = "This verifies that Glance can publish promoted BigTextStyle Live Updates with Android Advanced Protection enabled."
            )
        )
    }

    @Suppress("MagicNumber")
    private fun buildSampleSportsRequest(now: Long): LiveUpdateRequest {
        val sampleMatch = MatchSnapshot(
            eventId = "sample_pl",
            homeAbbr = "LIV",
            awayAbbr = "ARS",
            homeName = "Liverpool",
            awayName = "Arsenal",
            homeScore = "2",
            awayScore = "1",
            state = "in",
            shortDetail = "67'",
            startEpochMs = now - 67 * 60_000L,
            homeLogoUrl = "https://a.espncdn.com/i/teamlogos/soccer/500/364.png",
            awayLogoUrl = "https://a.espncdn.com/i/teamlogos/soccer/500/359.png",
            homeColorHex = "C8102E",
            awayColorHex = "063672"
        )
        val homeColor = SportsBadgeRenderer.readableSegmentColor(sampleMatch.homeColorHex, 0xFFC8102E.toInt())
        val awayColor = SportsBadgeRenderer.readableSegmentColor(sampleMatch.awayColorHex, 0xFF063672.toInt())
        val homeCrest = runCatching {
            SportsBadgeRenderer.renderTeamCrest(sampleMatch.homeLogoUrl, sampleMatch.homeAbbr, sampleMatch.homeColorHex, homeColor)
        }.logOnFailure(TAG, "Sample home crest render failed").getOrNull()
        val awayCrest = runCatching {
            SportsBadgeRenderer.renderTeamCrest(sampleMatch.awayLogoUrl, sampleMatch.awayAbbr, sampleMatch.awayColorHex, awayColor)
        }.logOnFailure(TAG, "Sample away crest render failed").getOrNull()
        val dualBadge = runCatching {
            if (homeCrest != null && awayCrest != null) {
                SportsBadgeRenderer.compositePreRenderedCrests(homeCrest, awayCrest)
            } else {
                SportsBadgeRenderer.renderMatchBadge(sampleMatch)
            }
        }.logOnFailure(TAG, "Sample match badge render failed").getOrNull()
        return LiveUpdateRequest(
            module = FeatureModule.SPORTS,
            notificationId = 9905,
            dedupKey = "test_sports",
            title = "${sampleMatch.homeName} ${sampleMatch.homeScore} – ${sampleMatch.awayScore} ${sampleMatch.awayName}",
            subText = "Premier League",
            shortChipText = "2-1 67'",
            largeIcon = dualBadge,
            template = LiveUpdateTemplate.Progress(
                body = "67' · 2nd Half · LIV 2–1 ARS",
                progress = SportsBadgeRenderer.estimateMatchProgress("in", "67'"),
                segments = listOf(
                    ProgressSegmentSpec(50, homeColor),
                    ProgressSegmentSpec(50, awayColor)
                ),
                points = listOf(ProgressPointSpec(50, 0xFFFFFFFF.toInt())),
                startIconBitmap = homeCrest,
                endIconBitmap = awayCrest,
                trackerIconRes = R.drawable.ic_notif_sports
            )
        )
    }

    private companion object {
        const val TAG = "MainViewModel"
    }
}
