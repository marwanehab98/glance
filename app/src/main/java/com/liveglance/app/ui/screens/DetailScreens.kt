package com.liveglance.app.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.FinanceTickerEntity
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.engine.finance.YahooSearchQuote
import com.liveglance.app.engine.listener.OrderPackageParser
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
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.theme.glanceCardBackground
import com.liveglance.app.ui.theme.glancePageBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PredictiveBackDetailScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listPadding = PaddingValues(
        start = 18.dp,
        end = 18.dp,
        top = statusTop + 72.dp,
        bottom = navBottom + 44.dp
    )
    val pageBackground = glancePageBackground()
    val cardBackground = glanceCardBackground()

    // NavHost 2.10+ drives real-time predictive back via SeekableTransitionState;
    // painting an opaque edge-to-edge PaySwitch background + matching top/bottom fadeout scrims keeps transitions crisp.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground)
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
            // Expressive circular tonal back button matching PaySwitch sub-pages
            Surface(
                modifier = Modifier
                    .size(44.dp)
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
                color = MaterialTheme.colorScheme.onSurface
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
    leagueTeams: List<EspnTeam>,
    isSearching: Boolean,
    onSelectLeague: (LeagueOption) -> Unit,
    onAddTeam: (LeagueOption, EspnTeam) -> Unit,
    onRemoveTeam: (String) -> Unit,
    onBack: () -> Unit
) {
    var selectedLeague by remember { mutableStateOf<LeagueOption?>(null) }
    var filterQuery by remember { mutableStateOf("") }

    PredictiveBackDetailScaffold(title = "Sports teams", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item { ExpressiveSectionLabel("Followed teams (${followedTeams.size})") }
            if (followedTeams.isEmpty()) {
                item {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "No teams selected",
                        subtitle = "Pick a league below to search & follow your teams.",
                        icon = Icons.Rounded.SportsSoccer,
                        useTertiaryBadge = true
                    )
                }
            } else {
                items(followedTeams.size, key = { followedTeams[it].id }) { idx ->
                    val team = followedTeams[idx]
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, followedTeams.size),
                        title = team.displayName,
                        subtitle = "${team.league.uppercase()} · ${team.abbreviation}",
                        icon = Icons.Rounded.SportsSoccer,
                        trailing = {
                            IconButton(onClick = { onRemoveTeam(team.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                            }
                        }
                    )
                }
            }

            item { ExpressiveSectionLabel("Browse ESPN leagues") }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EspnClient.supportedLeagues.forEach { league ->
                        FilterChip(
                            selected = selectedLeague == league,
                            onClick = {
                                selectedLeague = league
                                onSelectLeague(league)
                            },
                            label = { Text(league.label) }
                        )
                    }
                }
            }

            if (selectedLeague != null) {
                item {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("Filter teams in ${selectedLeague?.label}") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    )
                }

                if (isSearching) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else {
                    val filtered = leagueTeams.filter {
                        filterQuery.isBlank() || it.displayName.contains(filterQuery, ignoreCase = true)
                    }
                    items(filtered.size, key = { "espn_${filtered[it].id}" }) { idx ->
                        val team = filtered[idx]
                        val league = selectedLeague!!
                        val alreadyAdded = followedTeams.any { it.espnTeamId == team.id && it.league == league.league }
                        ExpressiveGroupedRow(
                            position = groupPositionFor(idx, filtered.size),
                            title = team.displayName,
                            subtitle = team.abbreviation,
                            icon = Icons.Rounded.SportsSoccer,
                            useTertiaryBadge = idx % 2 == 1,
                            badgeText = if (alreadyAdded) "Added" else null,
                            onClick = { if (!alreadyAdded) onAddTeam(league, team) },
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
    onSearch: (String) -> Unit,
    onAddTicker: (String, String) -> Unit,
    onRemoveTicker: (String) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }

    PredictiveBackDetailScaffold(title = "Finance watchlist", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search symbol (e.g. AAPL, BTC-USD)") },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onSearch(query) }) { Text("Find") }
                }
            }

            if (isSearching) {
                item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (searchResults.isNotEmpty()) {
                item { ExpressiveSectionLabel("Search results") }
                items(searchResults.size, key = { "res_${searchResults[it].symbol}" }) { idx ->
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

            item { ExpressiveSectionLabel("Watched tickers (${tickers.size})") }
            if (tickers.isEmpty()) {
                item {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "Watchlist is empty",
                        subtitle = "Search above to add stocks, ETFs, crypto, or gold.",
                        icon = Icons.AutoMirrored.Rounded.TrendingUp
                    )
                }
            } else {
                items(tickers.size, key = { tickers[it].symbol }) { idx ->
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
    onLoadInstalled: () -> Unit,
    onToggleApp: (String, String, String, Boolean) -> Unit,
    onBack: () -> Unit
) {
    var search by remember { mutableStateOf("") }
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
            item {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter installed apps…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
            }
            item { ExpressiveSectionLabel("${watchedPkgs.size} app(s) watched") }
            items(filtered.size, key = { filtered[it].packageName }) { idx ->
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
    var flightNo by remember { mutableStateOf("") }
    var origin by remember { mutableStateOf("") }
    var dest by remember { mutableStateOf("") }
    var gate by remember { mutableStateOf("") }
    var hoursFromNow by remember { mutableStateOf("2") }
    var durationHours by remember { mutableStateOf("3") }

    PredictiveBackDetailScaffold(title = "Travel & flights", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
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
                                onValueChange = { hoursFromNow = it },
                                label = { Text("Departs in (hrs)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = durationHours,
                                onValueChange = { durationHours = it },
                                label = { Text("Duration (hrs)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = {
                                if (flightNo.isNotBlank()) {
                                    val now = System.currentTimeMillis()
                                    val depHrs = hoursFromNow.toDoubleOrNull() ?: 2.0
                                    val durHrs = durationHours.toDoubleOrNull() ?: 3.0
                                    val depMs = now + (depHrs * 3_600_000L).toLong()
                                    val arrMs = depMs + (durHrs * 3_600_000L).toLong()
                                    onAddFlight(flightNo, origin, dest, depMs, arrMs, gate)
                                    flightNo = ""
                                    origin = ""
                                    dest = ""
                                    gate = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Add flight Live Update")
                        }
                    }
                }
            }

            item {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = "Watched airline apps",
                    subtitle = "Pick airline apps to mirror gate & delay alerts",
                    icon = Icons.Rounded.Apps,
                    useTertiaryBadge = true,
                    onClick = onOpenAirlineApps
                )
            }

            item { ExpressiveSectionLabel("Tracked flights (${flights.size})") }
            if (flights.isEmpty()) {
                item {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = "No flights tracked",
                        subtitle = "Calendar flights sync automatically or add one above.",
                        icon = Icons.Rounded.Flight
                    )
                }
            } else {
                val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                items(flights.size, key = { flights[it].id }) { idx ->
                    val f = flights[idx]
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, flights.size),
                        title = "${f.flightNumber} · ${f.origin} → ${f.destination}",
                        subtitle = "${fmt.format(Date(f.departureEpochMs))} · ${f.source}${if (f.gate.isNotBlank()) " · Gate ${f.gate}" else ""}",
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
    onSendTest: (String) -> Unit,
    onBack: () -> Unit
) {
    var sampleTitle by remember { mutableStateOf("Talabat Order") }
    var sampleBody by remember { mutableStateOf("Your courier is on the way! Arriving in 14 mins.") }
    var mode by remember { mutableStateOf("FOOD") }

    val parsedPreview = remember(sampleTitle, sampleBody, mode) {
        when (mode) {
            "FOOD" -> OrderPackageParser.parseFoodOrder(sampleTitle, sampleBody)?.let {
                "Matched FOOD · Stage=${it.stage.label} (${it.stage.progress}%) · ETA=${it.etaMinutes ?: "none"} min"
            } ?: "No food order stage matched."
            "PACKAGE" -> OrderPackageParser.parsePackageUpdate(sampleTitle, sampleBody)?.let {
                "Matched PACKAGE · Stage=${it.stage.label} (${it.stage.progress}%) · Chip=${it.stage.chip}"
            } ?: "No package status matched."
            else -> OrderPackageParser.parseAirlineAlert(sampleTitle, sampleBody)?.let {
                "Matched AIRLINE · Flight=${it.flightNumber ?: "-"} · Gate=${it.gate ?: "-"} · Status=${it.status}"
            } ?: "No airline alert matched."
        }
    }

    PredictiveBackDetailScaffold(title = "Test parser", onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("FOOD", "PACKAGE", "AIRLINE").forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = {
                                mode = m
                                when (m) {
                                    "FOOD" -> {
                                        sampleTitle = "Instashop"
                                        sampleBody = "المندوب في الطريق إليك خلال 15 دقيقة"
                                    }
                                    "PACKAGE" -> {
                                        sampleTitle = "Amazon Egypt"
                                        sampleBody = "Your package is out for delivery and arriving today."
                                    }
                                    "AIRLINE" -> {
                                        sampleTitle = "EgyptAir MS777"
                                        sampleBody = "Now boarding at Gate B12 Terminal 3."
                                    }
                                }
                            },
                            label = { Text(m) }
                        )
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = sampleTitle,
                    onValueChange = { sampleTitle = it },
                    label = { Text("Notification Title") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                OutlinedTextField(
                    value = sampleBody,
                    onValueChange = { sampleBody = it },
                    label = { Text("Notification Text (EN / AR)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = "Parser result",
                    subtitle = parsedPreview,
                    icon = Icons.Rounded.BugReport,
                    useTertiaryBadge = true
                )
            }
            item {
                Button(
                    onClick = { onSendTest(if (mode == "AIRLINE") "METRIC" else "PROGRESS") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Fire matching Live Update preview")
                }
            }
        }
    }
}
