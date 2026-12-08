package com.liveglance.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.network.ApiResult
import com.liveglance.app.engine.EngineScheduler
import com.liveglance.app.engine.sports.EspnClient
import com.liveglance.app.engine.sports.LeagueOption
import com.liveglance.app.ui.model.LeagueTeamUi
import com.liveglance.app.ui.model.LoadError
import com.liveglance.app.ui.model.SportsTeamUi
import com.liveglance.app.ui.model.TeamSearchUi
import com.liveglance.app.ui.model.toLoadError
import com.liveglance.app.ui.model.toUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

/** NavBackStackEntry-scoped ViewModel for [GlanceRoute.SportsConfig] (#4 Sports). */
class SportsConfigViewModel(private val container: AppContainer) : ViewModel() {

    private val db = container.db
    private val io = container.dispatchers.io

    val followedTeams: StateFlow<List<SportsTeamUi>> = db.sportsTeamDao().observeAll()
        .map { rows -> rows.map { it.toUi() } }
        .stateIn(viewModelScope, WhileUiSubscribed, emptyList())

    private val _teamSearchResults = MutableStateFlow<List<TeamSearchUi>>(emptyList())
    val teamSearchResults: StateFlow<List<TeamSearchUi>> = _teamSearchResults.asStateFlow()

    private val _leagueTeams = MutableStateFlow<List<LeagueTeamUi>>(emptyList())
    val leagueTeams: StateFlow<List<LeagueTeamUi>> = _leagueTeams.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _isLoadingLeague = MutableStateFlow(false)
    val isLoadingLeague: StateFlow<Boolean> = _isLoadingLeague.asStateFlow()

    private val _searchError = MutableStateFlow<LoadError?>(null)
    val searchError: StateFlow<LoadError?> = _searchError.asStateFlow()

    private val _leagueError = MutableStateFlow<LoadError?>(null)
    val leagueError: StateFlow<LoadError?> = _leagueError.asStateFlow()

    private var searchJob: Job? = null
    private var leagueJob: Job? = null

    init {
        migrateSoccerTeamsToAllCompetitions()
    }

    /** One-time, transactional collapse of legacy per-league soccer rows into a single "all competitions" follow. */
    private fun migrateSoccerTeamsToAllCompetitions() {
        viewModelScope.launch(io) {
            val soccerTeams = db.sportsTeamDao().getAll().filter { it.sport.equals("soccer", ignoreCase = true) }
            if (soccerTeams.none { it.league != EspnClient.ALL_COMPETITIONS_LEAGUE }) return@launch

            for ((espnId, rows) in soccerTeams.groupBy { it.espnTeamId }) {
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

    fun searchTeams(query: String) {
        val clean = query.trim()
        searchJob?.cancel()
        _searchError.value = null
        if (clean.length < 2) {
            searchJob = null
            _teamSearchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        _isSearching.value = true
        searchJob = viewModelScope.launch(io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val result = EspnClient.searchTeamsGlobalResult(clean)
                _teamSearchResults.value = (result as? ApiResult.Success)?.data?.map { it.toUi() }.orEmpty()
                _searchError.value = result.toLoadError()
            } finally {
                if (searchJob === thisJob) _isSearching.value = false
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        searchJob = null
        _teamSearchResults.value = emptyList()
        _searchError.value = null
        _isSearching.value = false
    }

    fun loadTeamsForLeague(option: LeagueOption) {
        leagueJob?.cancel()
        _leagueError.value = null
        _isLoadingLeague.value = true
        leagueJob = viewModelScope.launch(io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val result = EspnClient.fetchTeamsForLeagueResult(option.sport, option.league)
                _leagueTeams.value = (result as? ApiResult.Success)?.data?.map { it.toUi() }.orEmpty()
                _leagueError.value = result.toLoadError()
            } finally {
                if (leagueJob === thisJob) _isLoadingLeague.value = false
            }
        }
    }

    fun addTeamFromSearch(result: TeamSearchUi) {
        saveDeduplicatedTeam(
            sport = result.sport,
            rawLeague = result.league,
            espnTeamId = result.espnTeamId,
            displayName = result.displayName,
            abbreviation = result.abbreviation
        )
    }

    fun addTeam(option: LeagueOption, team: LeagueTeamUi) {
        saveDeduplicatedTeam(
            sport = option.sport,
            rawLeague = option.league,
            espnTeamId = team.id,
            displayName = team.displayName,
            abbreviation = team.abbreviation
        )
    }

    private fun saveDeduplicatedTeam(
        sport: String,
        rawLeague: String,
        espnTeamId: String,
        displayName: String,
        abbreviation: String
    ) {
        viewModelScope.launch(io) {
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
                    abbreviation = abbreviation.ifBlank { displayName.take(EspnClient.FALLBACK_ABBREVIATION_CHARS).uppercase(Locale.ROOT) }
                )
            )
            EngineScheduler.syncAllSchedules(container.appContext, container = container)
        }
    }

    fun removeTeam(id: String) {
        viewModelScope.launch(io) {
            db.sportsTeamDao().deleteById(id)
            EngineScheduler.syncAllSchedules(container.appContext, container = container)
        }
    }
}
