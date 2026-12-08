package com.liveglance.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSearchBar
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.model.FinanceTickerUi
import com.liveglance.app.ui.model.LoadError
import com.liveglance.app.ui.model.TickerSearchUi
import kotlinx.coroutines.delay

private const val TICKER_SEARCH_DEBOUNCE_MS = 420L

@Composable
fun FinanceConfigScreen(
    tickers: List<FinanceTickerUi>,
    searchResults: List<TickerSearchUi>,
    isSearching: Boolean,
    searchError: LoadError? = null,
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
        delay(TICKER_SEARCH_DEBOUNCE_MS)
        hasSearched = true
        lastSubmittedQuery = trimmed
        currentSearch(trimmed)
    }

    PredictiveBackDetailScaffold(title = stringResource(R.string.finance_title), onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "search_bar", contentType = "search_bar") {
                ExpressiveSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = stringResource(R.string.finance_search_placeholder),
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
                        title = stringResource(R.string.search_failed_title),
                        subtitle = stringResource(R.string.error_tap_to_retry, searchError.message()),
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
                        title = stringResource(R.string.finance_no_results_title),
                        subtitle = stringResource(R.string.finance_no_results_subtitle),
                        icon = Icons.Rounded.Search,
                        useTertiaryBadge = true
                    )
                }
            } else if (searchResults.isNotEmpty()) {
                item(key = "sec_results", contentType = "section_label") {
                    ExpressiveSectionLabel(stringResource(R.string.finance_results_header))
                }
                items(
                    count = searchResults.size,
                    key = { "res_${searchResults[it].symbol}" },
                    contentType = { "ticker_result" }
                ) { idx ->
                    val q = searchResults[idx]
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, searchResults.size),
                        title = q.symbol,
                        subtitle = stringResource(R.string.dot_separated_pair, q.displayName, q.exchange),
                        icon = GlanceIcons.TrendingUp,
                        useTertiaryBadge = true,
                        onClick = { onAddTicker(q.symbol, q.displayName) },
                        trailing = { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.action_add)) }
                    )
                }
            }

            item(key = "sec_watched", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.finance_watched_header, tickers.size))
            }
            if (tickers.isEmpty()) {
                item(key = "empty_watchlist", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = stringResource(R.string.finance_empty_title),
                        subtitle = stringResource(R.string.finance_empty_subtitle),
                        icon = GlanceIcons.TrendingUp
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
                        stringResource(R.string.finance_ticker_price, t.displayName, t.lastPrice, t.lastChangePercent)
                    } else {
                        t.displayName
                    }
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, tickers.size),
                        title = t.symbol,
                        subtitle = sub,
                        icon = GlanceIcons.TrendingUp,
                        trailing = {
                            IconButton(onClick = { onRemoveTicker(t.symbol) }) {
                                Icon(GlanceIcons.DeleteOutline, contentDescription = stringResource(R.string.action_remove))
                            }
                        }
                    )
                }
            }
        }
    }
}
