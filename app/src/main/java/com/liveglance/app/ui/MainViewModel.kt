package com.liveglance.app.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.core.data.ActivityLogEntity
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.FinanceTickerEntity
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.ProgressPointSpec
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.core.liveupdate.PublishResult
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.core.liveupdate.SystemStatusHelper
import com.liveglance.app.engine.EngineScheduler
import com.liveglance.app.engine.finance.YahooFinanceClient
import com.liveglance.app.engine.finance.YahooSearchQuote
import com.liveglance.app.engine.sports.EspnClient
import com.liveglance.app.engine.sports.EspnTeam
import com.liveglance.app.engine.sports.LeagueOption
import com.liveglance.app.engine.travel.FlightTrackerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = PreferencesStore(appContext)
    private val db = AppDatabase.getInstance(appContext)
    private val publisher = LiveUpdatePublisher(appContext, db)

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

    private val _readiness = MutableStateFlow(SystemStatusHelper.checkReadiness(appContext))
    val readiness: StateFlow<SystemReadiness> = _readiness.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _leagueTeams = MutableStateFlow<List<EspnTeam>>(emptyList())
    val leagueTeams: StateFlow<List<EspnTeam>> = _leagueTeams.asStateFlow()

    private val _teamSearchResults = MutableStateFlow<List<com.liveglance.app.engine.sports.TeamSearchResult>>(emptyList())
    val teamSearchResults: StateFlow<List<com.liveglance.app.engine.sports.TeamSearchResult>> = _teamSearchResults.asStateFlow()

    private val _tickerResults = MutableStateFlow<List<YahooSearchQuote>>(emptyList())
    val tickerResults: StateFlow<List<YahooSearchQuote>> = _tickerResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private var sportsSearchJob: Job? = null
    private var leagueLoadJob: Job? = null
    private var tickerSearchJob: Job? = null

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        migrateSoccerTeamsToAllCompetitions()
    }

    private fun migrateSoccerTeamsToAllCompetitions() {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = db.sportsTeamDao().getAll()
            val soccerTeams = existing.filter { it.sport.equals("soccer", ignoreCase = true) }
            val needsMigration = soccerTeams.any { it.league != EspnClient.ALL_COMPETITIONS_LEAGUE }
            if (!needsMigration) return@launch

            val grouped = soccerTeams.groupBy { it.espnTeamId }
            for ((espnId, rows) in grouped) {
                val primary = rows.first()
                rows.forEach { db.sportsTeamDao().deleteById(it.id) }
                db.sportsTeamDao().upsert(
                    SportsTeamEntity(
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
        _readiness.value = SystemStatusHelper.checkReadiness(appContext)
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun toggleModule(module: FeatureModule, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefs.setModuleEnabled(module, enabled)
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    fun refreshAllEngines() {
        EngineScheduler.triggerImmediateRefresh(appContext)
        _statusBanner.value = "Refreshing active modules…"
    }

    fun dismissActiveNotification(notificationId: Int) {
        publisher.cancel(notificationId)
    }

    fun clearActivityLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            db.activityLogDao().clearAll()
        }
    }

    // Settings mutators
    fun setDismissOriginal(module: FeatureModule, dismiss: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        prefs.setDismissOriginal(module, dismiss)
    }
    fun setUseFahrenheit(v: Boolean) = viewModelScope.launch(Dispatchers.IO) { prefs.setUseFahrenheit(v) }
    fun setAqiThreshold(v: Int) = viewModelScope.launch(Dispatchers.IO) { prefs.setAqiThreshold(v) }
    fun setFinanceThreshold(v: Double) = viewModelScope.launch(Dispatchers.IO) { prefs.setFinanceThreshold(v) }
    fun setCalendarLeadMinutes(v: Int) = viewModelScope.launch(Dispatchers.IO) { prefs.setCalendarLeadMinutes(v) }
    fun setQuietHours(enabled: Boolean, start: Int, end: Int) = viewModelScope.launch(Dispatchers.IO) {
        prefs.setQuietHours(enabled, start, end)
    }
    fun setLocalBedtime(enabled: Boolean, hour: Int, minute: Int) = viewModelScope.launch(Dispatchers.IO) {
        prefs.setLocalBedtime(enabled, hour, minute)
        EngineScheduler.syncAllSchedules(appContext)
    }
    fun setWeatherApiKey(key: String) = viewModelScope.launch(Dispatchers.IO) { prefs.setWeatherApiKey(key) }
    fun setFlightApiKey(key: String) = viewModelScope.launch(Dispatchers.IO) { prefs.setFlightApiKey(key) }

    // Sports (#4)
    fun searchSportsTeams(query: String) {
        val clean = query.trim()
        sportsSearchJob?.cancel()
        if (clean.length < 2) {
            _teamSearchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        sportsSearchJob = viewModelScope.launch(Dispatchers.IO) {
            _isSearching.value = true
            try {
                _teamSearchResults.value = EspnClient.searchTeamsGlobal(clean)
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun clearSportsSearch() {
        sportsSearchJob?.cancel()
        _teamSearchResults.value = emptyList()
        _isSearching.value = false
    }

    fun loadTeamsForLeague(option: LeagueOption) {
        leagueLoadJob?.cancel()
        leagueLoadJob = viewModelScope.launch(Dispatchers.IO) {
            _isSearching.value = true
            try {
                _leagueTeams.value = EspnClient.fetchTeamsForLeague(option.sport, option.league)
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun addSportsTeamFromSearch(result: com.liveglance.app.engine.sports.TeamSearchResult) {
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
            abbreviation = team.abbreviation.ifBlank { team.displayName.take(3).uppercase() }
        )
    }

    private fun saveDeduplicatedTeam(
        sport: String,
        rawLeague: String,
        espnTeamId: String,
        displayName: String,
        abbreviation: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val cleanSport = sport.lowercase()
            val storedLeague = EspnClient.normalizedLeagueForStorage(cleanSport, rawLeague)
            // Remove any older per-competition duplicates for this team
            db.sportsTeamDao().getAll()
                .filter { it.sport.equals(cleanSport, ignoreCase = true) && it.espnTeamId == espnTeamId }
                .forEach { db.sportsTeamDao().deleteById(it.id) }

            db.sportsTeamDao().upsert(
                SportsTeamEntity(
                    id = "$cleanSport:$storedLeague:$espnTeamId",
                    sport = cleanSport,
                    league = storedLeague,
                    espnTeamId = espnTeamId,
                    displayName = displayName,
                    abbreviation = abbreviation.ifBlank { displayName.take(3).uppercase() }
                )
            )
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    fun removeSportsTeam(id: String) = viewModelScope.launch(Dispatchers.IO) {
        db.sportsTeamDao().deleteById(id)
    }

    // Finance (#5)
    fun searchTickers(query: String) {
        val clean = query.trim()
        tickerSearchJob?.cancel()
        if (clean.isBlank()) {
            _tickerResults.value = emptyList()
            _isSearching.value = false
            return
        }
        tickerSearchJob = viewModelScope.launch(Dispatchers.IO) {
            _isSearching.value = true
            try {
                _tickerResults.value = YahooFinanceClient.searchTickers(clean)
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun clearTickerSearch() {
        tickerSearchJob?.cancel()
        _tickerResults.value = emptyList()
        _isSearching.value = false
    }

    fun addTicker(symbol: String, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val clean = symbol.trim().uppercase()
            if (clean.isBlank()) return@launch
            db.financeTickerDao().upsert(
                FinanceTickerEntity(symbol = clean, displayName = name.ifBlank { clean })
            )
            EngineScheduler.syncAllSchedules(appContext)
        }
    }

    fun removeTicker(symbol: String) = viewModelScope.launch(Dispatchers.IO) {
        db.financeTickerDao().deleteBySymbol(symbol)
    }

    // Watched Apps (#11, #12, #16)
    fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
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
                .sortedBy { it.label.lowercase() }
        }
    }

    fun toggleWatchedApp(pkg: String, label: String, category: String, currentlyWatched: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (currentlyWatched) {
                db.watchedAppDao().deleteByPackage(pkg)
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
        viewModelScope.launch(Dispatchers.IO) {
            db.trackedFlightDao().upsert(
                TrackedFlightEntity(
                    flightNumber = flightNumber.trim().uppercase(),
                    origin = origin.trim().uppercase().ifBlank { "DEP" },
                    destination = destination.trim().uppercase().ifBlank { "ARR" },
                    departureEpochMs = departureMs,
                    arrivalEpochMs = arrivalMs.coerceAtLeast(departureMs + 60 * 60_000L),
                    gate = gate.trim().uppercase(),
                    source = "MANUAL"
                )
            )
            FlightTrackerEngine.evaluateAndPublish(appContext)
        }
    }

    fun removeFlight(id: Long) = viewModelScope.launch(Dispatchers.IO) {
        db.trackedFlightDao().deleteById(id)
        FlightTrackerEngine.evaluateAndPublish(appContext)
    }

    // Built-in Live Updates Self-Test Playground
    fun sendTestLiveUpdate(style: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val req = when (style) {
                "METRIC" -> LiveUpdateRequest(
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

                "SPORTS" -> {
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
                    val dualBadge = runCatching {
                        com.liveglance.app.engine.sports.SportsBadgeRenderer.renderMatchBadge(sampleMatch)
                    }.getOrNull()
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

                "PROGRESS" -> LiveUpdateRequest(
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

                "CHRONO" -> LiveUpdateRequest(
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

                else -> LiveUpdateRequest(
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
            _statusBanner.value = if (result.posted) {
                "Posted $style · Promotable=${result.promotableCharacteristics} · SystemAllowed=${result.systemAllowsPromotion}"
            } else {
                "Skipped: ${result.skippedReason}"
            }
        }
    }
}
