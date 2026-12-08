package com.liveglance.app.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.FinanceTickerEntity
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.engine.ai.InstalledLlmModel
import com.liveglance.app.engine.ai.LlmBackendPreference
import com.liveglance.app.engine.ai.LlmClassificationResult
import com.liveglance.app.engine.ai.LlmDownloadState
import com.liveglance.app.engine.ai.LlmEngineStatus
import com.liveglance.app.engine.ai.LocalLlmCatalog
import com.liveglance.app.engine.ai.LocalLlmModelSpec
import com.liveglance.app.engine.ai.formatBytes
import com.liveglance.app.engine.finance.YahooSearchQuote
import com.liveglance.app.engine.sports.EspnClient
import com.liveglance.app.engine.sports.EspnTeam
import com.liveglance.app.engine.sports.LeagueOption
import com.liveglance.app.ui.InstalledAppInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.liveglance.app.ui.components.EdgeToEdgeBottomScrim
import com.liveglance.app.ui.components.EdgeToEdgeTopScrim
import com.liveglance.app.ui.components.ExpressiveFilterChip
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSearchBar
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.theme.glanceCardBackground
import com.liveglance.app.ui.theme.glancePageBackground
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PredictiveBackDetailScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    val layoutDirection = LocalLayoutDirection.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
    val listPadding = PaddingValues(
        start = 18.dp + cutoutPadding.calculateStartPadding(layoutDirection),
        end = 18.dp + cutoutPadding.calculateEndPadding(layoutDirection),
        top = statusTop + 72.dp,
        bottom = navBottom + 44.dp
    )
    val pageBackground = glancePageBackground()
    val cardBackground = glanceCardBackground()

    // NavHost 2.10+ drives real-time predictive back via SeekableTransitionState;
    // painting an opaque edge-to-edge background + matching top/bottom fadeout scrims keeps transitions crisp.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground)
            .imePadding()
    ) {
        content(listPadding)

        EdgeToEdgeTopScrim(
            extraHeight = 80.dp,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Expressive circular tonal back button (48dp a11y target)
            Surface(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                shape = CircleShape,
                color = cardBackground,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        EdgeToEdgeBottomScrim(
            extraHeight = 44.dp,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
fun SportsConfigScreen(
    followedTeams: List<SportsTeamEntity>,
    teamSearchResults: List<com.liveglance.app.engine.sports.TeamSearchResult>,
    leagueTeams: List<EspnTeam>,
    isSearching: Boolean,
    isLoadingLeague: Boolean = isSearching,
    searchError: String? = null,
    leagueError: String? = null,
    onSearchTeams: (String) -> Unit,
    onClearSearch: () -> Unit,
    onAddSearchTeam: (com.liveglance.app.engine.sports.TeamSearchResult) -> Unit,
    onSelectLeague: (LeagueOption) -> Unit,
    onAddTeam: (LeagueOption, EspnTeam) -> Unit,
    onRemoveTeam: (String) -> Unit,
    onBack: () -> Unit
) {
    var globalQuery by rememberSaveable { mutableStateOf("") }
    var lastSubmittedQuery by rememberSaveable { mutableStateOf("") }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    var selectedLeagueKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedLeague = remember(selectedLeagueKey) {
        EspnClient.supportedLeagues.firstOrNull { "${it.sport}:${it.league}" == selectedLeagueKey }
    }
    var filterQuery by rememberSaveable { mutableStateOf("") }

    val currentSearchTeams by rememberUpdatedState(onSearchTeams)
    val currentClearSearch by rememberUpdatedState(onClearSearch)
    val filteredLeagueTeams = remember(leagueTeams, filterQuery) {
        leagueTeams.filter {
            filterQuery.isBlank() || it.displayName.contains(filterQuery, ignoreCase = true)
        }
    }

    LaunchedEffect(globalQuery) {
        val trimmed = globalQuery.trim()
        if (trimmed.length < 2) {
            hasSearched = false
            lastSubmittedQuery = ""
            currentClearSearch()
            return@LaunchedEffect
        }
        if (trimmed == lastSubmittedQuery) return@LaunchedEffect
        delay(420)
        selectedLeagueKey = null
        hasSearched = true
        lastSubmittedQuery = trimmed
        currentSearchTeams(trimmed)
    }

    PredictiveBackDetailScaffold(title = "Sports teams", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "sec_followed", contentType = "section_label") { ExpressiveSectionLabel("Followed teams (${followedTeams.size})") }
            if (followedTeams.isEmpty()) {
                item(key = "empty_followed", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "No teams selected",
                        subtitle = "Search any team below — soccer teams automatically follow all competitions.",
                        icon = Icons.Rounded.SportsSoccer,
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
                        "All competitions"
                    } else {
                        team.league.uppercase(Locale.ROOT)
                    }
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, followedTeams.size),
                        title = team.displayName,
                        subtitle = "$scopeLabel · ${team.abbreviation}",
                        icon = Icons.Rounded.SportsSoccer,
                        trailing = {
                            IconButton(onClick = { onRemoveTeam(team.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                            }
                        }
                    )
                }
            }

            item(key = "sec_add", contentType = "section_label") { ExpressiveSectionLabel("Add teams") }
            item(key = "search_bar", contentType = "search_bar") {
                ExpressiveSearchBar(
                    query = globalQuery,
                    onQueryChange = { globalQuery = it },
                    placeholder = "Search any team…",
                    isLoading = isSearching && selectedLeague == null,
                    onSubmit = {
                        val trimmed = globalQuery.trim()
                        if (trimmed.length >= 2) {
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
                        title = "Search failed",
                        subtitle = "$searchError · Tap to retry",
                        icon = Icons.Rounded.Refresh,
                        useTertiaryBadge = true,
                        onClick = {
                            val trimmed = globalQuery.trim()
                            if (trimmed.length >= 2) onSearchTeams(trimmed)
                        }
                    )
                }
            } else if (selectedLeague == null && hasSearched && !isSearching && teamSearchResults.isEmpty()) {
                item(key = "no_teams", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "No teams found",
                        subtitle = "Try another team name or browse a league below.",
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
                        subtitle = "${item.leagueLabel} · ${item.abbreviation}",
                        icon = Icons.Rounded.SportsSoccer,
                        useTertiaryBadge = idx % 2 == 1,
                        badgeText = if (alreadyAdded) "Added" else null,
                        onClick = { if (!alreadyAdded) onAddSearchTeam(item) },
                        trailing = if (!alreadyAdded) {
                            { Icon(Icons.Rounded.Add, contentDescription = "Add") }
                        } else null
                    )
                }
            }

            item(key = "sec_browse", contentType = "section_label") { ExpressiveSectionLabel("Browse by league") }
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
                                if (isSelected) {
                                    selectedLeagueKey = null
                                    filterQuery = ""
                                } else {
                                    selectedLeagueKey = "${league.sport}:${league.league}"
                                    filterQuery = ""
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
                        placeholder = "Filter ${activeLeague.label}…",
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
                            title = "Could not load ${activeLeague.label}",
                            subtitle = "$leagueError · Tap to retry",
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
                            "All competitions · ${team.abbreviation}"
                        } else {
                            team.abbreviation
                        }
                        ExpressiveGroupedRow(
                            position = groupPositionFor(idx, filteredLeagueTeams.size),
                            title = team.displayName,
                            subtitle = sub,
                            icon = Icons.Rounded.SportsSoccer,
                            useTertiaryBadge = idx % 2 == 1,
                            badgeText = if (alreadyAdded) "Added" else null,
                            onClick = { if (!alreadyAdded) onAddTeam(activeLeague, team) },
                            trailing = if (!alreadyAdded) {
                                { Icon(Icons.Rounded.Add, contentDescription = "Add") }
                            } else null
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FinanceConfigScreen(
    tickers: List<FinanceTickerEntity>,
    searchResults: List<YahooSearchQuote>,
    isSearching: Boolean,
    searchError: String? = null,
    onSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onAddTicker: (String, String) -> Unit,
    onRemoveTicker: (String) -> Unit,
    onBack: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var lastSubmittedQuery by rememberSaveable { mutableStateOf("") }
    var hasSearched by rememberSaveable { mutableStateOf(false) }

    val currentSearch by rememberUpdatedState(onSearch)
    val currentClearSearch by rememberUpdatedState(onClearSearch)

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            hasSearched = false
            lastSubmittedQuery = ""
            currentClearSearch()
            return@LaunchedEffect
        }
        if (trimmed == lastSubmittedQuery) return@LaunchedEffect
        delay(420)
        hasSearched = true
        lastSubmittedQuery = trimmed
        currentSearch(trimmed)
    }

    PredictiveBackDetailScaffold(title = "Finance watchlist", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "search_bar", contentType = "search_bar") {
                ExpressiveSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "Search symbol or company…",
                    isLoading = isSearching,
                    onSubmit = {
                        val trimmed = query.trim()
                        if (trimmed.isNotEmpty()) {
                            hasSearched = true
                            lastSubmittedQuery = trimmed
                            onSearch(trimmed)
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

            if (searchError != null && !isSearching) {
                item(key = "search_error", contentType = "error") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "Search failed",
                        subtitle = "$searchError · Tap to retry",
                        icon = Icons.Rounded.Refresh,
                        useTertiaryBadge = true,
                        onClick = {
                            val trimmed = query.trim()
                            if (trimmed.isNotEmpty()) onSearch(trimmed)
                        }
                    )
                }
            } else if (hasSearched && !isSearching && searchResults.isEmpty()) {
                item(key = "no_tickers", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "No tickers found",
                        subtitle = "Try a stock symbol, ETF, or crypto pair (e.g. AAPL, BTC-USD).",
                        icon = Icons.Rounded.Search,
                        useTertiaryBadge = true
                    )
                }
            } else if (searchResults.isNotEmpty()) {
                item(key = "sec_results", contentType = "section_label") { ExpressiveSectionLabel("Search results") }
                items(
                    count = searchResults.size,
                    key = { "res_${searchResults[it].symbol}" },
                    contentType = { "ticker_result" }
                ) { idx ->
                    val q = searchResults[idx]
                    val name = q.shortname.ifBlank { q.longname.ifBlank { q.symbol } }
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, searchResults.size),
                        title = q.symbol,
                        subtitle = "$name · ${q.exchange}",
                        icon = Icons.AutoMirrored.Rounded.TrendingUp,
                        useTertiaryBadge = true,
                        onClick = { onAddTicker(q.symbol, name) },
                        trailing = { Icon(Icons.Rounded.Add, contentDescription = "Add") }
                    )
                }
            }

            item(key = "sec_watched", contentType = "section_label") { ExpressiveSectionLabel("Watched tickers (${tickers.size})") }
            if (tickers.isEmpty()) {
                item(key = "empty_watchlist", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "Watchlist is empty",
                        subtitle = "Search above to add stocks, ETFs, crypto, or gold.",
                        icon = Icons.AutoMirrored.Rounded.TrendingUp
                    )
                }
            } else {
                items(
                    count = tickers.size,
                    key = { tickers[it].symbol },
                    contentType = { "watched_ticker" }
                ) { idx ->
                    val t = tickers[idx]
                    val sub = if (t.lastPrice > 0.0) {
                        String.format(Locale.US, "%s · %.2f (%+.1f%%)", t.displayName, t.lastPrice, t.lastChangePercent)
                    } else {
                        t.displayName
                    }
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, tickers.size),
                        title = t.symbol,
                        subtitle = sub,
                        icon = Icons.AutoMirrored.Rounded.TrendingUp,
                        trailing = {
                            IconButton(onClick = { onRemoveTicker(t.symbol) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun WatchedAppsScreen(
    category: String,
    title: String,
    installedApps: List<InstalledAppInfo>,
    watchedApps: List<WatchedAppEntity>,
    activeLlmModelName: String?,
    onOpenLocalAiModel: () -> Unit,
    dismissOriginal: Boolean,
    onToggleDismissOriginal: (Boolean) -> Unit,
    onLoadInstalled: () -> Unit,
    onToggleApp: (String, String, String, Boolean) -> Unit,
    onBack: () -> Unit
) {
    var search by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { onLoadInstalled() }

    val watchedPkgs = remember(watchedApps, category) {
        watchedApps.filter { it.category == category }.map { it.packageName }.toSet()
    }
    val filtered = remember(installedApps, search, watchedPkgs) {
        installedApps
            .filter { search.isBlank() || it.label.contains(search, true) || it.packageName.contains(search, true) }
            .sortedByDescending { it.packageName in watchedPkgs }
    }

    PredictiveBackDetailScaffold(title = title, onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "ai_banner", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.TOP,
                    title = if (activeLlmModelName != null) {
                        "On-device AI · $activeLlmModelName"
                    } else {
                        "Download on-device AI model"
                    },
                    subtitle = if (activeLlmModelName != null) {
                        "Classifying notifications offline (ignores promos & ads)"
                    } else {
                        "Required to classify Food, Package & Airline alerts offline"
                    },
                    icon = Icons.Rounded.AutoAwesome,
                    selected = activeLlmModelName != null,
                    onClick = onOpenLocalAiModel,
                    badgeText = if (activeLlmModelName != null) "Ready" else "Setup"
                )
            }
            item(key = "dismiss_orig", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.BOTTOM,
                    title = "Dismiss original notifications",
                    subtitle = "Remove the source app's alert once Glance promotes it",
                    icon = Icons.Rounded.DeleteOutline,
                    useTertiaryBadge = dismissOriginal,
                    onClick = { onToggleDismissOriginal(!dismissOriginal) },
                    trailing = {
                        ExpressiveSwitch(
                            checked = dismissOriginal,
                            onCheckedChange = onToggleDismissOriginal
                        )
                    }
                )
            }
            item(key = "spacer", contentType = "spacer") { Spacer(Modifier.height(10.dp)) }
            item(key = "search_bar", contentType = "search_bar") {
                ExpressiveSearchBar(
                    query = search,
                    onQueryChange = { search = it },
                    placeholder = "Filter installed apps…",
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            item(key = "sec_watched", contentType = "section_label") { ExpressiveSectionLabel("${watchedPkgs.size} app(s) watched") }
            items(
                count = filtered.size,
                key = { filtered[it].packageName },
                contentType = { "app_row" }
            ) { idx ->
                val app = filtered[idx]
                val checked = app.packageName in watchedPkgs
                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, filtered.size),
                    title = app.label,
                    subtitle = app.packageName,
                    icon = Icons.Rounded.Apps,
                    useTertiaryBadge = checked,
                    onClick = { onToggleApp(app.packageName, app.label, category, checked) },
                    trailing = {
                        ExpressiveSwitch(
                            checked = checked,
                            onCheckedChange = { onToggleApp(app.packageName, app.label, category, checked) }
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun FlightTrackerScreen(
    flights: List<TrackedFlightEntity>,
    onAddFlight: (String, String, String, Long, Long, String) -> Unit,
    onRemoveFlight: (Long) -> Unit,
    onOpenAirlineApps: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var flightNo by rememberSaveable { mutableStateOf("") }
    var origin by rememberSaveable { mutableStateOf("") }
    var dest by rememberSaveable { mutableStateOf("") }
    var gate by rememberSaveable { mutableStateOf("") }
    var hoursFromNow by rememberSaveable { mutableStateOf("2") }
    var durationHours by rememberSaveable { mutableStateOf("3") }
    var formError by rememberSaveable { mutableStateOf<String?>(null) }

    val dateFmt = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }
    val timeFmt = remember(context) { DateFormat.getTimeFormat(context) }

    PredictiveBackDetailScaffold(title = "Travel & flights", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "manual_form", contentType = "form") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = glanceCardBackground(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Track a flight manually", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = flightNo,
                                onValueChange = { flightNo = it },
                                label = { Text("Flight # (MS777)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = gate,
                                onValueChange = { gate = it },
                                label = { Text("Gate (opt)") },
                                singleLine = true,
                                modifier = Modifier.weight(0.7f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = origin,
                                onValueChange = { origin = it },
                                label = { Text("From (CAI)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = dest,
                                onValueChange = { dest = it },
                                label = { Text("To (LHR)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hoursFromNow,
                                onValueChange = {
                                    hoursFromNow = it
                                    formError = null
                                },
                                label = { Text("Departs in (hrs)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = durationHours,
                                onValueChange = {
                                    durationHours = it
                                    formError = null
                                },
                                label = { Text("Duration (hrs)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (formError != null) {
                            Text(
                                text = formError.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = {
                                val depHrs = hoursFromNow.toDoubleOrNull()
                                val durHrs = durationHours.toDoubleOrNull()
                                when {
                                    flightNo.isBlank() -> formError = "Enter a flight number"
                                    depHrs == null || !depHrs.isFinite() || depHrs < 0.0 || depHrs > 8760.0 ->
                                        formError = "Departure hours must be between 0 and 8760"
                                    durHrs == null || !durHrs.isFinite() || durHrs <= 0.0 || durHrs > 24.0 ->
                                        formError = "Duration must be between 0.25 and 24 hours"
                                    else -> {
                                        val now = System.currentTimeMillis()
                                        val depMs = now + (depHrs * 3_600_000L).toLong()
                                        val arrMs = depMs + (durHrs * 3_600_000L).toLong()
                                        onAddFlight(flightNo, origin, dest, depMs, arrMs, gate)
                                        flightNo = ""
                                        origin = ""
                                        dest = ""
                                        gate = ""
                                        formError = null
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Add flight Live Update")
                        }
                    }
                }
            }

            item(key = "airline_apps", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = "Watched airline apps",
                    subtitle = "Pick airline apps to mirror gate & delay alerts",
                    icon = Icons.Rounded.Apps,
                    useTertiaryBadge = true,
                    onClick = onOpenAirlineApps
                )
            }

            item(key = "sec_flights", contentType = "section_label") { ExpressiveSectionLabel("Tracked flights (${flights.size})") }
            if (flights.isEmpty()) {
                item(key = "empty_flights", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "No flights tracked",
                        subtitle = "Calendar flights sync automatically or add one above.",
                        icon = Icons.Rounded.Flight
                    )
                }
            } else {
                items(
                    count = flights.size,
                    key = { flights[it].id },
                    contentType = { "flight_row" }
                ) { idx ->
                    val f = flights[idx]
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, flights.size),
                        title = "${f.flightNumber} · ${f.origin} → ${f.destination}",
                        subtitle = "${dateFmt.format(Date(f.departureEpochMs))}, ${timeFmt.format(Date(f.departureEpochMs))} · ${f.source}${if (f.gate.isNotBlank()) " · Gate ${f.gate}" else ""}",
                        icon = Icons.Rounded.Flight,
                        trailing = {
                            IconButton(onClick = { onRemoveFlight(f.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun TestParserScreen(
    activeLlmModelName: String?,
    llmEngineStatus: LlmEngineStatus,
    llmTestResult: LlmClassificationResult?,
    isTestingLlm: Boolean,
    onRunLlmTest: (category: String, appName: String, title: String, body: String, channelName: String, hasBigPicture: Boolean) -> Unit,
    onOpenLocalAiModel: () -> Unit,
    onSendTest: (String) -> Unit,
    onBack: () -> Unit
) {
    var sampleApp by rememberSaveable { mutableStateOf("talabat") }
    var sampleTitle by rememberSaveable { mutableStateOf("talabat") }
    var sampleBody by rememberSaveable {
        mutableStateOf(
            "Get EGP 300 off when you pay with your Banque Misr credit card on talabat Mart, delivered to your door in just 15 minutes."
        )
    }
    var sampleChannel by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf("FOOD") }

    PredictiveBackDetailScaffold(title = "On-device AI sandbox", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "active_model", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = if (activeLlmModelName != null) {
                        "Active model · $activeLlmModelName"
                    } else {
                        "No on-device AI model installed"
                    },
                    subtitle = when (llmEngineStatus) {
                        is LlmEngineStatus.Ready -> "Loaded on ${llmEngineStatus.backendName} · Ready for instant classification"
                        is LlmEngineStatus.Loading -> "Loading ${llmEngineStatus.modelName} into memory…"
                        is LlmEngineStatus.Error -> llmEngineStatus.message
                        LlmEngineStatus.Unloaded -> if (activeLlmModelName != null) {
                            "Will load on first run and auto-unload when idle"
                        } else {
                            "Tap here to download Gemma 4 E2B or Qwen3 0.6B"
                        }
                    },
                    icon = Icons.Rounded.AutoAwesome,
                    selected = activeLlmModelName != null,
                    onClick = onOpenLocalAiModel,
                    badgeText = if (activeLlmModelName != null) "Manage" else "Install"
                )
            }

            item(key = "preset_chips", contentType = "chips") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpressiveFilterChip(
                        label = "Talabat Promo",
                        selected = mode == "FOOD" && sampleBody.contains("Banque Misr"),
                        onClick = {
                            mode = "FOOD"
                            sampleApp = "talabat"
                            sampleTitle = "talabat"
                            sampleChannel = ""
                            sampleBody = "Get EGP 300 off when you pay with your Banque Misr credit card on talabat Mart, delivered to your door in just 15 minutes."
                        }
                    )
                    ExpressiveFilterChip(
                        label = "Arabic Delivery",
                        selected = mode == "FOOD" && sampleBody.contains("المندوب"),
                        onClick = {
                            mode = "FOOD"
                            sampleApp = "Instashop"
                            sampleTitle = "Instashop"
                            sampleChannel = "Order Updates"
                            sampleBody = "المندوب في الطريق إليك خلال 15 دقيقة"
                        }
                    )
                    ExpressiveFilterChip(
                        label = "Amazon Package",
                        selected = mode == "PACKAGE",
                        onClick = {
                            mode = "PACKAGE"
                            sampleApp = "Amazon Egypt"
                            sampleTitle = "Out for delivery"
                            sampleChannel = "Shipment Tracking"
                            sampleBody = "Your package is out for delivery and arriving today."
                        }
                    )
                    ExpressiveFilterChip(
                        label = "EgyptAir Flight",
                        selected = mode == "AIRLINE",
                        onClick = {
                            mode = "AIRLINE"
                            sampleApp = "EgyptAir"
                            sampleTitle = "EgyptAir MS777"
                            sampleChannel = "Flight Alerts"
                            sampleBody = "Now boarding at Gate B12 Terminal 3."
                        }
                    )
                }
            }

            item(key = "mode_chips", contentType = "chips") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("FOOD", "PACKAGE", "AIRLINE").forEach { m ->
                        ExpressiveFilterChip(
                            label = m,
                            selected = mode == m,
                            onClick = { mode = m }
                        )
                    }
                }
            }

            item(key = "field_title", contentType = "field") {
                OutlinedTextField(
                    value = sampleTitle,
                    onValueChange = { sampleTitle = it },
                    label = { Text("Notification Title") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "field_body", contentType = "field") {
                OutlinedTextField(
                    value = sampleBody,
                    onValueChange = { sampleBody = it },
                    label = { Text("Notification Text (EN / AR / Franco)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "field_channel", contentType = "field") {
                OutlinedTextField(
                    value = sampleChannel,
                    onValueChange = { sampleChannel = it },
                    label = { Text("Channel Name (optional, e.g. Promotions / Order Updates)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item(key = "btn_classify", contentType = "action") {
                Button(
                    onClick = {
                        onRunLlmTest(mode, sampleApp, sampleTitle, sampleBody, sampleChannel, false)
                    },
                    enabled = activeLlmModelName != null && !isTestingLlm,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isTestingLlm) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Running on-device AI…")
                    } else {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Classify with ${activeLlmModelName ?: "on-device AI"}")
                    }
                }
            }

            if (llmTestResult != null) {
                item(key = "llm_result", contentType = "result") {
                    val verdict = if (llmTestResult.isLiveUpdate) {
                        "PROMOTE · Stage=${llmTestResult.stage}" +
                            (llmTestResult.etaMinutes?.let { " · ETA=${it}m" }.orEmpty()) +
                            (llmTestResult.flightNumber?.let { " · Flight=$it" }.orEmpty()) +
                            (llmTestResult.gate?.let { " · Gate=$it" }.orEmpty())
                    } else {
                        "IGNORED (Not a live update)"
                    }
                    val detail = buildString {
                        if (llmTestResult.reason.isNotBlank()) appendLine(llmTestResult.reason)
                        append("${llmTestResult.latencyMs} ms · ${llmTestResult.backendUsed.ifBlank { "On-device" }}")
                    }
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = verdict,
                        subtitle = detail,
                        icon = if (llmTestResult.isLiveUpdate) Icons.Rounded.CheckCircle else Icons.Rounded.BugReport,
                        selected = llmTestResult.isLiveUpdate,
                        useTertiaryBadge = !llmTestResult.isLiveUpdate
                    )
                }
            }

            item(key = "btn_preview", contentType = "action") {
                FilledTonalButton(
                    onClick = { onSendTest(if (mode == "AIRLINE") "METRIC" else "PROGRESS") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Fire matching Live Update preview")
                }
            }
        }
    }
}

@Composable
fun LocalAiModelScreen(
    selectedModelId: String,
    backendPreference: LlmBackendPreference,
    installedModels: List<InstalledLlmModel>,
    downloadState: LlmDownloadState,
    engineStatus: LlmEngineStatus,
    onRefreshInstalled: () -> Unit,
    onDownloadPreset: (LocalLlmModelSpec) -> Unit,
    onCancelDownload: () -> Unit,
    onDismissDownloadError: () -> Unit = {},
    onImportLocalFile: () -> Unit,
    onSelectModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onSelectBackend: (LlmBackendPreference) -> Unit,
    onWarmUp: () -> Unit,
    onUnload: () -> Unit,
    onOpenSandbox: () -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(Unit) { onRefreshInstalled() }

    val installedById = remember(installedModels) { installedModels.associateBy { it.id } }
    val customModels = remember(installedModels) { installedModels.filter { it.isCustom } }
    val isBusyDownloading = downloadState is LlmDownloadState.Downloading || downloadState is LlmDownloadState.Importing

    PredictiveBackDetailScaffold(title = "On-device AI model", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Engine status summary card
            item(key = "engine_status", contentType = "summary") {
                val activeInstalled = installedById[selectedModelId]
                val statusTitle = when (engineStatus) {
                    is LlmEngineStatus.Ready -> "${engineStatus.modelName} loaded (${engineStatus.backendName})"
                    is LlmEngineStatus.Loading -> "Loading ${engineStatus.modelName}…"
                    is LlmEngineStatus.Error -> "Engine error"
                    LlmEngineStatus.Unloaded -> activeInstalled?.let { "${it.displayName} ready on disk" }
                        ?: "No AI model installed yet"
                }
                val statusSub = when (engineStatus) {
                    is LlmEngineStatus.Ready -> "Running 100% offline inside Glance · auto-unloads after 3m idle"
                    is LlmEngineStatus.Loading -> "Initializing LiteRT-LM weights off the main thread…"
                    is LlmEngineStatus.Error -> engineStatus.message
                    LlmEngineStatus.Unloaded -> if (activeInstalled != null) {
                        "Wakes automatically for watched Food, Package & Airline alerts, then unloads to save RAM"
                    } else {
                        "Download a free Apache 2.0 model below (no login or API key needed) to replace keyword matching."
                    }
                }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = glanceCardBackground(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = statusTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = statusSub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (activeInstalled != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (engineStatus is LlmEngineStatus.Ready) {
                                    OutlinedButton(
                                        onClick = onUnload,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Unload RAM") }
                                } else {
                                    FilledTonalButton(
                                        onClick = onWarmUp,
                                        enabled = engineStatus !is LlmEngineStatus.Loading,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Warm up") }
                                }
                                Button(
                                    onClick = onOpenSandbox,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Test sandbox") }
                            }
                        }
                    }
                }
            }

            // Active download / import / error card
            when (downloadState) {
                is LlmDownloadState.Downloading -> {
                    item(key = "dl_progress", contentType = "progress") {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Downloading ${downloadState.modelName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    IconButton(onClick = onCancelDownload) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Cancel download")
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { downloadState.progressFraction },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "${formatBytes(downloadState.bytesDownloaded)} / ${formatBytes(downloadState.totalBytes)} (${(downloadState.progressFraction * 100).toInt()}%)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                is LlmDownloadState.Importing -> {
                    item(key = "dl_importing", contentType = "progress") {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Importing ${downloadState.fileName}…",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                is LlmDownloadState.Error -> {
                    item(key = "dl_error", contentType = "error") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = downloadState.message,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onDismissDownloadError) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }
                }
                LlmDownloadState.Idle -> Unit
            }

            // Downloadable free Apache 2.0 models
            item(key = "sec_presets", contentType = "section_label") { ExpressiveSectionLabel("Free offline models (Apache 2.0)") }

            items(
                count = LocalLlmCatalog.presets.size,
                key = { LocalLlmCatalog.presets[it].id },
                contentType = { "preset_model" }
            ) { idx ->
                val spec = LocalLlmCatalog.presets[idx]
                val installed = installedById[spec.id]
                val isSelected = selectedModelId == spec.id && installed != null
                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, LocalLlmCatalog.presets.size),
                    title = "${spec.displayName} · ${spec.sizeLabel}",
                    subtitle = "${spec.subtitle} · ${spec.license}",
                    icon = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.Memory,
                    selected = isSelected,
                    useTertiaryBadge = idx % 2 == 1,
                    onClick = {
                        if (installed != null) {
                            onSelectModel(spec.id)
                        } else if (!isBusyDownloading) {
                            onDownloadPreset(spec)
                        }
                    },
                    trailing = {
                        if (installed != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isSelected) {
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = { onDeleteModel(spec.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete model")
                                }
                            }
                        } else {
                            IconButton(
                                onClick = { onDownloadPreset(spec) },
                                enabled = !isBusyDownloading
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = "Download ${spec.displayName}")
                            }
                        }
                    }
                )
            }

            // Custom imported models
            if (customModels.isNotEmpty()) {
                item(key = "sec_custom", contentType = "section_label") { ExpressiveSectionLabel("Imported local models") }
                items(
                    count = customModels.size,
                    key = { customModels[it].id },
                    contentType = { "custom_model" }
                ) { idx ->
                    val m = customModels[idx]
                    val isSelected = selectedModelId == m.id
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, customModels.size),
                        title = m.displayName,
                        subtitle = "${formatBytes(m.sizeBytes)} · Custom .litertlm",
                        icon = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.Memory,
                        selected = isSelected,
                        onClick = { onSelectModel(m.id) },
                        trailing = {
                            IconButton(onClick = { onDeleteModel(m.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete")
                            }
                        }
                    )
                }
            }

            item(key = "import_local", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = "Import local .litertlm model",
                    subtitle = "Load any LiteRT-LM file from device storage (zero permissions)",
                    icon = Icons.Rounded.FolderOpen,
                    useTertiaryBadge = true,
                    onClick = { if (!isBusyDownloading) onImportLocalFile() }
                )
            }

            // Compute backend selector
            item(key = "sec_backend", contentType = "section_label") { ExpressiveSectionLabel("Compute acceleration") }

            item(key = "backend_chips", contentType = "chips") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LlmBackendPreference.entries.forEach { pref ->
                        ExpressiveFilterChip(
                            label = pref.label,
                            selected = backendPreference == pref,
                            onClick = { onSelectBackend(pref) }
                        )
                    }
                }
            }
        }
    }
}
