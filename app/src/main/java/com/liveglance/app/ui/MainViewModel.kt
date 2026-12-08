package com.liveglance.app.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.core.data.ActivityLogEntity
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.FinanceTickerEntity
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.core.liveupdate.PublishResult
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.core.liveupdate.SystemStatusHelper
import com.liveglance.app.core.network.ApiResult
import com.liveglance.app.engine.EngineScheduler
import com.liveglance.app.engine.ai.InstalledLlmModel
import com.liveglance.app.engine.ai.LlmBackendPreference
import com.liveglance.app.engine.ai.LlmClassificationResult
import com.liveglance.app.engine.ai.LlmDownloadState
import com.liveglance.app.engine.ai.LlmEngineStatus
import com.liveglance.app.engine.ai.LocalLlmModelManager
import com.liveglance.app.engine.ai.LocalLlmModelSpec
import com.liveglance.app.engine.ai.LocalLlmNotificationClassifier
import com.liveglance.app.engine.ai.NotificationClassificationInput
import com.liveglance.app.engine.finance.YahooFinanceClient
import com.liveglance.app.engine.finance.YahooSearchQuote
import com.liveglance.app.engine.sports.EspnClient
import com.liveglance.app.engine.sports.EspnTeam
import com.liveglance.app.engine.sports.LeagueOption
import com.liveglance.app.engine.sports.TeamSearchResult
import com.liveglance.app.engine.travel.FlightTrackerEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

enum class TestUpdateStyle {
    METRIC,
    PROGRESS,
    SPORTS,
    CHRONO,
    BIG_TEXT;

    companion object {
        fun fromKey(key: String): TestUpdateStyle =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: BIG_TEXT
    }
}

@Immutable
data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

class MainViewModel(
    application: Application,
    private val container: AppContainer
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        container = LiveGlanceApp.container(application)
    )

    private val appContext = container.appContext
    private val dispatchers = container.dispatchers
    private val prefs = container.preferencesStore
    private val db = container.db
    private val publisher = container.publisher

    val settings: StateFlow<AppSettings> = prefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val sportsTeams: StateFlow<List<SportsTeamEntity>> = db.sportsTeamDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val financeTickers: StateFlow<List<FinanceTickerEntity>> = db.financeTickerDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val watchedApps: StateFlow<List<WatchedAppEntity>> = db.watchedAppDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trackedFlights: StateFlow<List<TrackedFlightEntity>> = db.trackedFlightDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activityLogs: StateFlow<List<ActivityLogEntity>> = db.activityLogDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeLogs: StateFlow<List<ActivityLogEntity>> = db.activityLogDao().observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val installedLlmModels: StateFlow<List<InstalledLlmModel>> = LocalLlmModelManager.installedModels
    val llmDownloadState: StateFlow<LlmDownloadState> = LocalLlmModelManager.downloadState
    val llmEngineStatus: StateFlow<LlmEngineStatus> = LocalLlmNotificationClassifier.engineStatus

    private val _llmTestResult = MutableStateFlow<LlmClassificationResult?>(null)
    val llmTestResult: StateFlow<LlmClassificationResult?> = _llmTestResult.asStateFlow()

    private val _isTestingLlm = MutableStateFlow(false)
    val isTestingLlm: StateFlow<Boolean> = _isTestingLlm.asStateFlow()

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

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _leagueTeams = MutableStateFlow<List<EspnTeam>>(emptyList())
    val leagueTeams: StateFlow<List<EspnTeam>> = _leagueTeams.asStateFlow()

    private val _teamSearchResults = MutableStateFlow<List<TeamSearchResult>>(emptyList())
    val teamSearchResults: StateFlow<List<TeamSearchResult>> = _teamSearchResults.asStateFlow()

    private val _tickerResults = MutableStateFlow<List<YahooSearchQuote>>(emptyList())
    val tickerResults: StateFlow<List<YahooSearchQuote>> = _tickerResults.asStateFlow()

    private val _isSearchingSports = MutableStateFlow(false)
    val isSearchingSports: StateFlow<Boolean> = _isSearchingSports.asStateFlow()

    private val _isLoadingLeague = MutableStateFlow(false)
    val isLoadingLeague: StateFlow<Boolean> = _isLoadingLeague.asStateFlow()

    private val _isSearchingTickers = MutableStateFlow(false)
    val isSearchingTickers: StateFlow<Boolean> = _isSearchingTickers.asStateFlow()

    private val _sportsSearchError = MutableStateFlow<String?>(null)
    val sportsSearchError: StateFlow<String?> = _sportsSearchError.asStateFlow()

    private val _leagueLoadError = MutableStateFlow<String?>(null)
    val leagueLoadError: StateFlow<String?> = _leagueLoadError.asStateFlow()

    private val _tickerSearchError = MutableStateFlow<String?>(null)
    val tickerSearchError: StateFlow<String?> = _tickerSearchError.asStateFlow()

    private var sportsSearchJob: Job? = null
    private var leagueLoadJob: Job? = null
    private var tickerSearchJob: Job? = null
    private var llmTestJob: Job? = null

    private val _bannerEvents = Channel<String>(Channel.BUFFERED)
    val bannerEvents: Flow<String> = _bannerEvents.receiveAsFlow()

    init {
        refreshReadiness()
        migrateSoccerTeamsToAllCompetitions()
        viewModelScope.launch(dispatchers.io) {
            LocalLlmModelManager.refreshInstalled(appContext)
        }
    }

    internal fun emitBanner(message: String) {
        _bannerEvents.trySend(message)
    }

    private fun migrateSoccerTeamsToAllCompetitions() {
        viewModelScope.launch(dispatchers.io) {
            val existing = db.sportsTeamDao().getAll()
            val soccerTeams = existing.filter { it.sport.equals("soccer", ignoreCase = true) }
            val needsMigration = soccerTeams.any { it.league != EspnClient.ALL_COMPETITIONS_LEAGUE }
            if (!needsMigration) return@launch

            val grouped = soccerTeams.groupBy { it.espnTeamId }
            for ((espnId, rows) in grouped) {
                val primary = rows.first()
                db.sportsTeamDao().replaceTeams(
                    deleteIds = rows.map { it.id },
                    replacement = SportsTeamEntity(
                        id = "soccer:${EspnClient.ALL_COMPETITIONS_LEAGUE}:$espnId",
                        sport = "soccer",
                        league = EspnClient.ALL_COMPETITIONS_LEAGUE,
                        espnTeamId = espnId,
                        displayName = primary.displayName,
                        abbreviation = primary.abbreviation
                    )
                )
            }
        }
    }

    fun refreshReadiness() {
        viewModelScope.launch(dispatchers.io) {
            _readiness.value = SystemStatusHelper.checkReadiness(appContext)
        }
    }

    fun toggleModule(module: FeatureModule, enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            prefs.setModuleEnabled(module, enabled)
            EngineScheduler.syncAllSchedules(appContext, allowForegroundServiceStart = true)
        }
    }

    fun refreshAllEngines() {
        EngineScheduler.triggerImmediateRefresh(appContext)
        emitBanner("Refreshing active modules…")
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
        viewModelScope.launch(dispatchers.io) {
            prefs.setDismissOriginal(module, dismiss)
        }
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
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    fun setWeatherApiKey(key: String) {
        viewModelScope.launch(dispatchers.io) { prefs.setWeatherApiKey(key) }
    }

    // Sports (#4)
    fun searchSportsTeams(query: String) {
        val clean = query.trim()
        sportsSearchJob?.cancel()
        _sportsSearchError.value = null
        if (clean.length < 2) {
            sportsSearchJob = null
            _teamSearchResults.value = emptyList()
            _isSearchingSports.value = false
            return
        }
        _isSearchingSports.value = true
        sportsSearchJob = viewModelScope.launch(dispatchers.io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                when (val result = EspnClient.searchTeamsGlobalResult(clean)) {
                    is ApiResult.Success -> {
                        _teamSearchResults.value = result.data
                        _sportsSearchError.value = null
                    }
                    is ApiResult.HttpError -> {
                        _teamSearchResults.value = emptyList()
                        _sportsSearchError.value = result.message
                    }
                    is ApiResult.NetworkError -> {
                        _teamSearchResults.value = emptyList()
                        _sportsSearchError.value = result.message
                    }
                }
            } finally {
                if (sportsSearchJob === thisJob) {
                    _isSearchingSports.value = false
                }
            }
        }
    }

    fun clearSportsSearch() {
        sportsSearchJob?.cancel()
        sportsSearchJob = null
        _teamSearchResults.value = emptyList()
        _sportsSearchError.value = null
        _isSearchingSports.value = false
    }

    fun loadTeamsForLeague(option: LeagueOption) {
        leagueLoadJob?.cancel()
        _leagueLoadError.value = null
        _isLoadingLeague.value = true
        leagueLoadJob = viewModelScope.launch(dispatchers.io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                when (val result = EspnClient.fetchTeamsForLeagueResult(option.sport, option.league)) {
                    is ApiResult.Success -> {
                        _leagueTeams.value = result.data
                        _leagueLoadError.value = null
                    }
                    is ApiResult.HttpError -> {
                        _leagueTeams.value = emptyList()
                        _leagueLoadError.value = result.message
                    }
                    is ApiResult.NetworkError -> {
                        _leagueTeams.value = emptyList()
                        _leagueLoadError.value = result.message
                    }
                }
            } finally {
                if (leagueLoadJob === thisJob) {
                    _isLoadingLeague.value = false
                }
            }
        }
    }

    fun addSportsTeamFromSearch(result: TeamSearchResult) {
        saveDeduplicatedTeam(
            sport = result.sport,
            rawLeague = result.league,
            espnTeamId = result.espnTeamId,
            displayName = result.displayName,
            abbreviation = result.abbreviation
        )
    }

    fun addSportsTeam(option: LeagueOption, team: EspnTeam) {
        saveDeduplicatedTeam(
            sport = option.sport,
            rawLeague = option.league,
            espnTeamId = team.id,
            displayName = team.displayName,
            abbreviation = team.abbreviation.ifBlank { team.displayName.take(3).uppercase(Locale.ROOT) }
        )
    }

    private fun saveDeduplicatedTeam(
        sport: String,
        rawLeague: String,
        espnTeamId: String,
        displayName: String,
        abbreviation: String
    ) {
        viewModelScope.launch(dispatchers.io) {
            val cleanSport = sport.lowercase(Locale.ROOT)
            val storedLeague = EspnClient.normalizedLeagueForStorage(cleanSport, rawLeague)
            val duplicateIds = db.sportsTeamDao().getAll()
                .filter { it.sport.equals(cleanSport, ignoreCase = true) && it.espnTeamId == espnTeamId }
                .map { it.id }

            db.sportsTeamDao().replaceTeams(
                deleteIds = duplicateIds,
                replacement = SportsTeamEntity(
                    id = "$cleanSport:$storedLeague:$espnTeamId",
                    sport = cleanSport,
                    league = storedLeague,
                    espnTeamId = espnTeamId,
                    displayName = displayName,
                    abbreviation = abbreviation.ifBlank { displayName.take(3).uppercase(Locale.ROOT) }
                )
            )
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    fun removeSportsTeam(id: String) {
        viewModelScope.launch(dispatchers.io) {
            db.sportsTeamDao().deleteById(id)
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    // Finance (#5)
    fun searchTickers(query: String) {
        val clean = query.trim()
        tickerSearchJob?.cancel()
        _tickerSearchError.value = null
        if (clean.isBlank()) {
            tickerSearchJob = null
            _tickerResults.value = emptyList()
            _isSearchingTickers.value = false
            return
        }
        _isSearchingTickers.value = true
        tickerSearchJob = viewModelScope.launch(dispatchers.io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                when (val result = YahooFinanceClient.searchTickersResult(clean)) {
                    is ApiResult.Success -> {
                        _tickerResults.value = result.data
                        _tickerSearchError.value = null
                    }
                    is ApiResult.HttpError -> {
                        _tickerResults.value = emptyList()
                        _tickerSearchError.value = result.message
                    }
                    is ApiResult.NetworkError -> {
                        _tickerResults.value = emptyList()
                        _tickerSearchError.value = result.message
                    }
                }
            } finally {
                if (tickerSearchJob === thisJob) {
                    _isSearchingTickers.value = false
                }
            }
        }
    }

    fun clearTickerSearch() {
        tickerSearchJob?.cancel()
        tickerSearchJob = null
        _tickerResults.value = emptyList()
        _tickerSearchError.value = null
        _isSearchingTickers.value = false
    }

    fun addTicker(symbol: String, name: String) {
        viewModelScope.launch(dispatchers.io) {
            val clean = symbol.trim().uppercase(Locale.ROOT)
            if (clean.isBlank()) return@launch
            db.financeTickerDao().upsert(
                FinanceTickerEntity(symbol = clean, displayName = name.ifBlank { clean })
            )
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    fun removeTicker(symbol: String) {
        viewModelScope.launch(dispatchers.io) {
            db.financeTickerDao().deleteBySymbol(symbol)
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    // Watched Apps (#11, #12, #16)
    fun loadInstalledApps() {
        viewModelScope.launch(dispatchers.io) {
            val pm = appContext.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            _installedApps.value = resolved
                .mapNotNull { ri ->
                    val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == appContext.packageName) return@mapNotNull null
                    InstalledAppInfo(pkg, ri.loadLabel(pm).toString())
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase(Locale.ROOT) }
        }
    }

    fun toggleWatchedApp(pkg: String, label: String, category: String, currentlyWatched: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            if (currentlyWatched) {
                db.watchedAppDao().deleteByPackageAndCategory(pkg, category)
            } else {
                db.watchedAppDao().upsert(WatchedAppEntity(pkg, label, category))
            }
        }
    }

    // Flights (#16)
    fun addManualFlight(
        flightNumber: String,
        origin: String,
        destination: String,
        departureMs: Long,
        arrivalMs: Long,
        gate: String
    ) {
        viewModelScope.launch(dispatchers.io) {
            db.trackedFlightDao().upsert(
                TrackedFlightEntity(
                    flightNumber = flightNumber.trim().uppercase(Locale.ROOT),
                    origin = origin.trim().uppercase(Locale.ROOT).ifBlank { "DEP" },
                    destination = destination.trim().uppercase(Locale.ROOT).ifBlank { "ARR" },
                    departureEpochMs = departureMs,
                    arrivalEpochMs = arrivalMs.coerceAtLeast(departureMs + 60 * 60_000L),
                    gate = gate.trim().uppercase(Locale.ROOT),
                    source = "MANUAL"
                )
            )
            FlightTrackerEngine.evaluateAndPublish(appContext)
        }
    }

    fun removeFlight(id: Long) {
        viewModelScope.launch(dispatchers.io) {
            db.trackedFlightDao().deleteById(id)
            FlightTrackerEngine.evaluateAndPublish(appContext)
        }
    }

    // Built-in Live Updates Self-Test Playground
    fun sendTestLiveUpdate(style: String) = sendTestLiveUpdate(TestUpdateStyle.fromKey(style))

    fun sendTestLiveUpdate(style: TestUpdateStyle) {
        viewModelScope.launch(dispatchers.io) {
            val now = container.clock.millis()
            val req = when (style) {
                TestUpdateStyle.METRIC -> LiveUpdateRequest(
                    module = FeatureModule.WEATHER,
                    notificationId = 9901,
                    dedupKey = "test_metric",
                    title = "Rain",
                    shortChipText = "16°C",
                    smallIconRes = com.liveglance.app.R.drawable.ic_notif_weather_rain,
                    template = LiveUpdateTemplate.Metric(
                        metrics = listOf(
                            LiveMetricItem("Temp", LiveMetricValue.IntVal(16, "°C")),
                            LiveMetricItem("Feels", LiveMetricValue.IntVal(14, "°C")),
                            LiveMetricItem("Rain", LiveMetricValue.IntVal(65, "%"))
                        ),
                        criticalIndex = 0
                    )
                )

                TestUpdateStyle.SPORTS -> {
                    val sampleMatch = com.liveglance.app.engine.sports.MatchSnapshot(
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
                    val homeColor = com.liveglance.app.engine.sports.SportsBadgeRenderer.readableSegmentColor(
                        sampleMatch.homeColorHex, 0xFFC8102E.toInt()
                    )
                    val awayColor = com.liveglance.app.engine.sports.SportsBadgeRenderer.readableSegmentColor(
                        sampleMatch.awayColorHex, 0xFF063672.toInt()
                    )
                    val homeCrest = runCatching {
                        com.liveglance.app.engine.sports.SportsBadgeRenderer.renderTeamCrest(
                            sampleMatch.homeLogoUrl, sampleMatch.homeAbbr, sampleMatch.homeColorHex, homeColor
                        )
                    }.getOrNull()
                    val awayCrest = runCatching {
                        com.liveglance.app.engine.sports.SportsBadgeRenderer.renderTeamCrest(
                            sampleMatch.awayLogoUrl, sampleMatch.awayAbbr, sampleMatch.awayColorHex, awayColor
                        )
                    }.getOrNull()
                    val dualBadge = if (homeCrest != null && awayCrest != null) {
                        runCatching {
                            com.liveglance.app.engine.sports.SportsBadgeRenderer.compositePreRenderedCrests(homeCrest, awayCrest)
                        }.getOrNull()
                    } else {
                        runCatching {
                            com.liveglance.app.engine.sports.SportsBadgeRenderer.renderMatchBadge(sampleMatch)
                        }.getOrNull()
                    }
                    LiveUpdateRequest(
                        module = FeatureModule.SPORTS,
                        notificationId = 9905,
                        dedupKey = "test_sports",
                        title = "${sampleMatch.homeName} ${sampleMatch.homeScore} – ${sampleMatch.awayScore} ${sampleMatch.awayName}",
                        subText = "Premier League",
                        shortChipText = "2-1 67'",
                        largeIcon = dualBadge,
                        template = LiveUpdateTemplate.Progress(
                            body = "67' · 2nd Half · LIV 2–1 ARS",
                            progress = com.liveglance.app.engine.sports.SportsBadgeRenderer.estimateMatchProgress("in", "67'"),
                            segments = listOf(
                                ProgressSegmentSpec(50, homeColor),
                                ProgressSegmentSpec(50, awayColor)
                            ),
                            points = listOf(ProgressPointSpec(50, 0xFFFFFFFF.toInt())),
                            startIconBitmap = homeCrest,
                            endIconBitmap = awayCrest,
                            trackerIconRes = com.liveglance.app.R.drawable.ic_notif_sports
                        )
                    )
                }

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
                    smallIconRes = com.liveglance.app.R.drawable.ic_notif_weather_storm,
                    template = LiveUpdateTemplate.BigText(
                        summary = "Promoted BigText Live Update verification",
                        expandedText = "This verifies that Glance can publish promoted BigTextStyle Live Updates with Android Advanced Protection enabled."
                    )
                )
            }

            val result: PublishResult = publisher.publish(req, bypassDismissCheck = true)
            emitBanner(
                if (result.posted) {
                    "Posted ${style.name} · Promotable=${result.promotableCharacteristics} · SystemAllowed=${result.systemAllowsPromotion}"
                } else {
                    "Skipped: ${result.skippedReason}"
                }
            )
        }
    }

    // On-device LiteRT-LM AI model management
    fun refreshLlmModels() {
        viewModelScope.launch(dispatchers.io) {
            LocalLlmModelManager.refreshInstalled(appContext)
        }
    }

    fun downloadLlmModel(spec: LocalLlmModelSpec) {
        LocalLlmModelManager.clearDownloadError()
        LocalLlmModelManager.startDownload(appContext, spec)
    }

    fun cancelLlmDownload() {
        LocalLlmModelManager.cancelDownload(appContext)
    }

    fun clearLlmDownloadError() {
        LocalLlmModelManager.clearDownloadError()
    }

    fun importLlmModel(uri: Uri) {
        LocalLlmModelManager.clearDownloadError()
        LocalLlmModelManager.importLocalModel(appContext, uri) { result ->
            result.onSuccess { imported ->
                emitBanner("Imported ${imported.displayName}")
            }.onFailure { err ->
                emitBanner(err.message ?: "Model import failed")
            }
        }
    }

    fun selectLlmModel(modelId: String) {
        viewModelScope.launch(dispatchers.io) {
            prefs.setSelectedLlmModelId(modelId)
            LocalLlmNotificationClassifier.unload()
        }
    }

    fun deleteLlmModel(modelId: String) {
        viewModelScope.launch(dispatchers.io) {
            LocalLlmModelManager.deleteModel(appContext, modelId)
            emitBanner("Removed model from storage")
        }
    }

    fun setLlmBackendPreference(pref: LlmBackendPreference) {
        viewModelScope.launch(dispatchers.io) {
            prefs.setLlmBackendPreference(pref.key)
            LocalLlmNotificationClassifier.unload()
        }
    }

    fun warmUpLlm() {
        viewModelScope.launch(dispatchers.io) {
            val ok = LocalLlmNotificationClassifier.warmUp(appContext)
            emitBanner(
                if (ok) {
                    "On-device AI model loaded and ready"
                } else {
                    "Could not load model — check downloaded file or switch to CPU"
                }
            )
        }
    }

    fun unloadLlm() {
        viewModelScope.launch(dispatchers.io) {
            LocalLlmNotificationClassifier.unload()
            emitBanner("Unloaded AI model from memory")
        }
    }

    fun runLlmTestClassification(
        category: String,
        appName: String,
        title: String,
        body: String,
        channelName: String = "",
        hasBigPicture: Boolean = false
    ) {
        llmTestJob?.cancel()
        _isTestingLlm.value = true
        _llmTestResult.value = null
        llmTestJob = viewModelScope.launch(dispatchers.io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val res = LocalLlmNotificationClassifier.classify(
                    context = appContext,
                    input = NotificationClassificationInput(
                        category = category,
                        appName = appName.ifBlank { "TestApp" },
                        title = title,
                        body = body,
                        channelName = channelName.takeIf { it.isNotBlank() },
                        hasBigPicture = hasBigPicture
                    )
                )
                _llmTestResult.value = res
                if (res == null) {
                    emitBanner("Download and select Gemma 4 or Qwen3 first")
                }
            } finally {
                if (llmTestJob === thisJob) {
                    _isTestingLlm.value = false
                }
            }
        }
    }

    companion object {
        fun factory(application: Application, container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    MainViewModel(application, container) as T
            }
    }
}
