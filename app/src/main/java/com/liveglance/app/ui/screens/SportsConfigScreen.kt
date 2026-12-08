package com.liveglance.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.engine.sports.EspnClient
import com.liveglance.app.engine.sports.LeagueOption
import com.liveglance.app.ui.components.ExpressiveFilterChip
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSearchBar
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.model.LeagueTeamUi
import com.liveglance.app.ui.model.LoadError
import com.liveglance.app.ui.model.SportsTeamUi
import com.liveglance.app.ui.model.TeamSearchUi
import kotlinx.coroutines.delay
import java.util.Locale

private const val SEARCH_DEBOUNCE_MS = 420L
private const val MIN_TEAM_QUERY_LENGTH = 2

private fun LeagueOption.saveKey(): String = "$sport:$league"

@Composable
@Suppress("ComplexCondition")
fun SportsConfigScreen(
    followedTeams: List<SportsTeamUi>,
    teamSearchResults: List<TeamSearchUi>,
    leagueTeams: List<LeagueTeamUi>,
    isSearching: Boolean,
    isLoadingLeague: Boolean = isSearching,
    searchError: LoadError? = null,
    leagueError: LoadError? = null,
    onSearchTeams: (String) -> Unit,
    onClearSearch: () -> Unit,
    onAddSearchTeam: (TeamSearchUi) -> Unit,
    onSelectLeague: (LeagueOption) -> Unit,
    onAddTeam: (LeagueOption, LeagueTeamUi) -> Unit,
    onRemoveTeam: (String) -> Unit,
    onBack: () -> Unit
) {
    var globalQuery by rememberSaveable { mutableStateOf("") }
    var lastSubmittedQuery by rememberSaveable { mutableStateOf("") }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    // Persist only the stable "sport:league" key so the selected league survives rotation/process death
    var selectedLeagueKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedLeague = remember(selectedLeagueKey) {
        EspnClient.supportedLeagues.firstOrNull { it.saveKey() == selectedLeagueKey }
    }
    var filterQuery by rememberSaveable { mutableStateOf("") }

    val currentSearchTeams by rememberUpdatedState(onSearchTeams)
    val currentClearSearch by rememberUpdatedState(onClearSearch)
    val currentSelectLeague by rememberUpdatedState(onSelectLeague)
    val filteredLeagueTeams = remember(leagueTeams, filterQuery) {
        leagueTeams.filter {
            filterQuery.isBlank() || it.displayName.contains(filterQuery, ignoreCase = true)
        }
    }

    // After process death the saved league key is restored but the recreated ViewModel has no
    // teams loaded yet: re-request the restored league once so the browse list isn't empty.
    LaunchedEffect(selectedLeague) {
        val league = selectedLeague
        if (league != null && leagueTeams.isEmpty() && !isLoadingLeague && leagueError == null) {
            currentSelectLeague(league)
        }
    }

    LaunchedEffect(globalQuery) {
        val trimmed = globalQuery.trim()
        if (trimmed.length < MIN_TEAM_QUERY_LENGTH) {
            hasSearched = false
            lastSubmittedQuery = ""
            currentClearSearch()
            return@LaunchedEffect
        }
        if (trimmed == lastSubmittedQuery) return@LaunchedEffect
        delay(SEARCH_DEBOUNCE_MS)
        selectedLeagueKey = null
        hasSearched = true
        lastSubmittedQuery = trimmed
        currentSearchTeams(trimmed)
    }

    val addedBadge = stringResource(R.string.badge_added)
    val addLabel = stringResource(R.string.action_add)

    PredictiveBackDetailScaffold(title = stringResource(R.string.sports_title), onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "sec_followed", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.sports_followed_header, followedTeams.size))
            }
            if (followedTeams.isEmpty()) {
                item(key = "empty_followed", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = stringResource(R.string.sports_empty_title),
                        subtitle = stringResource(R.string.sports_empty_subtitle),
                        icon = GlanceIcons.SportsSoccer,
                        useTertiaryBadge = true
                    )
                }
            } else {
                items(
                    count = followedTeams.size,
                    key = { followedTeams[it].id },
                    contentType = { "followed_team" }
                ) { idx ->
                    val team = followedTeams[idx]
                    val scopeLabel = if (team.league == EspnClient.ALL_COMPETITIONS_LEAGUE) {
                        stringResource(R.string.sports_all_competitions)
                    } else {
                        team.league.uppercase(Locale.ROOT)
                    }
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, followedTeams.size),
                        title = team.displayName,
                        subtitle = stringResource(R.string.dot_separated_pair, scopeLabel, team.abbreviation),
                        icon = GlanceIcons.SportsSoccer,
                        trailing = {
                            IconButton(onClick = { onRemoveTeam(team.id) }) {
                                Icon(GlanceIcons.DeleteOutline, contentDescription = stringResource(R.string.action_remove))
                            }
                        }
                    )
                }
            }

            item(key = "sec_add", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.sports_add_header))
            }
            item(key = "search_bar", contentType = "search_bar") {
                ExpressiveSearchBar(
                    query = globalQuery,
                    onQueryChange = { globalQuery = it },
                    placeholder = stringResource(R.string.sports_search_placeholder),
                    isLoading = isSearching && selectedLeague == null,
                    onSubmit = {
                        val trimmed = globalQuery.trim()
                        if (trimmed.length >= MIN_TEAM_QUERY_LENGTH) {
                            selectedLeagueKey = null
                            hasSearched = true
                            lastSubmittedQuery = trimmed
                            onSearchTeams(trimmed)
                        }
                    },
                    onClear = {
                        hasSearched = false
                        lastSubmittedQuery = ""
                        onClearSearch()
                    },
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            if (selectedLeague == null && searchError != null && !isSearching) {
                item(key = "search_error", contentType = "error") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = stringResource(R.string.search_failed_title),
                        subtitle = stringResource(R.string.error_tap_to_retry, searchError.message()),
                        icon = Icons.Rounded.Refresh,
                        useTertiaryBadge = true,
                        onClick = {
                            val trimmed = globalQuery.trim()
                            if (trimmed.length >= MIN_TEAM_QUERY_LENGTH) onSearchTeams(trimmed)
                        }
                    )
                }
            } else if (selectedLeague == null && hasSearched && !isSearching && teamSearchResults.isEmpty()) {
                item(key = "no_teams", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = stringResource(R.string.sports_no_results_title),
                        subtitle = stringResource(R.string.sports_no_results_subtitle),
                        icon = Icons.Rounded.Search,
                        useTertiaryBadge = true
                    )
                }
            } else if (teamSearchResults.isNotEmpty() && selectedLeague == null) {
                items(
                    count = teamSearchResults.size,
                    key = { "search_${teamSearchResults[it].sport}_${teamSearchResults[it].espnTeamId}" },
                    contentType = { "search_result" }
                ) { idx ->
                    val item = teamSearchResults[idx]
                    val alreadyAdded = followedTeams.any {
                        it.sport.equals(item.sport, ignoreCase = true) && it.espnTeamId == item.espnTeamId
                    }
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, teamSearchResults.size),
                        title = item.displayName,
                        subtitle = stringResource(R.string.dot_separated_pair, item.leagueLabel, item.abbreviation),
                        icon = GlanceIcons.SportsSoccer,
                        useTertiaryBadge = idx % 2 == 1,
                        badgeText = if (alreadyAdded) addedBadge else null,
                        onClick = { if (!alreadyAdded) onAddSearchTeam(item) },
                        trailing = if (!alreadyAdded) {
                            { Icon(Icons.Rounded.Add, contentDescription = addLabel) }
                        } else {
                            null
                        }
                    )
                }
            }

            item(key = "sec_browse", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.sports_browse_header))
            }
            item(key = "league_chips", contentType = "chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EspnClient.supportedLeagues.forEach { league ->
                        val isSelected = selectedLeague == league
                        ExpressiveFilterChip(
                            label = league.label,
                            selected = isSelected,
                            onClick = {
                                filterQuery = ""
                                if (isSelected) {
                                    selectedLeagueKey = null
                                } else {
                                    selectedLeagueKey = league.saveKey()
                                    onSelectLeague(league)
                                }
                            }
                        )
                    }
                }
            }

            val activeLeague = selectedLeague
            if (activeLeague != null) {
                item(key = "league_filter", contentType = "search_bar") {
                    ExpressiveSearchBar(
                        query = filterQuery,
                        onQueryChange = { filterQuery = it },
                        placeholder = stringResource(R.string.sports_filter_placeholder, activeLeague.label),
                        isLoading = isLoadingLeague,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                if (isLoadingLeague) {
                    item(key = "league_loading", contentType = "loading") {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (leagueError != null) {
                    item(key = "league_error", contentType = "error") {
                        ExpressiveGroupedRow(
                            position = GroupPosition.SINGLE,
                            title = stringResource(R.string.sports_league_error_title, activeLeague.label),
                            subtitle = stringResource(R.string.error_tap_to_retry, leagueError.message()),
                            icon = Icons.Rounded.Refresh,
                            useTertiaryBadge = true,
                            onClick = { onSelectLeague(activeLeague) }
                        )
                    }
                } else {
                    items(
                        count = filteredLeagueTeams.size,
                        key = { "espn_${filteredLeagueTeams[it].id}" },
                        contentType = { "league_team" }
                    ) { idx ->
                        val team = filteredLeagueTeams[idx]
                        val alreadyAdded = followedTeams.any {
                            it.sport.equals(activeLeague.sport, ignoreCase = true) && it.espnTeamId == team.id
                        }
                        val sub = if (activeLeague.sport == "soccer") {
                            stringResource(
                                R.string.dot_separated_pair,
                                stringResource(R.string.sports_all_competitions),
                                team.abbreviation
                            )
                        } else {
                            team.abbreviation
                        }
                        ExpressiveGroupedRow(
                            position = groupPositionFor(idx, filteredLeagueTeams.size),
                            title = team.displayName,
                            subtitle = sub,
                            icon = GlanceIcons.SportsSoccer,
                            useTertiaryBadge = idx % 2 == 1,
                            badgeText = if (alreadyAdded) addedBadge else null,
                            onClick = { if (!alreadyAdded) onAddTeam(activeLeague, team) },
                            trailing = if (!alreadyAdded) {
                                { Icon(Icons.Rounded.Add, contentDescription = addLabel) }
                            } else {
                                null
                            }
                        )
                    }
                }
            }
        }
    }
}
