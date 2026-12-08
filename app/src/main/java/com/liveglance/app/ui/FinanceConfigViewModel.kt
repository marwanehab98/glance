package com.liveglance.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.core.data.FinanceTickerEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.network.ApiResult
import com.liveglance.app.engine.EngineScheduler
import com.liveglance.app.engine.finance.YahooFinanceClient
import com.liveglance.app.ui.model.FinanceTickerUi
import com.liveglance.app.ui.model.LoadError
import com.liveglance.app.ui.model.TickerSearchUi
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

/** NavBackStackEntry-scoped ViewModel for [GlanceRoute.FinanceConfig] (#5 Finance). */
class FinanceConfigViewModel(private val container: AppContainer) : ViewModel() {

    private val db = container.db
    private val io = container.dispatchers.io

    val tickers: StateFlow<List<FinanceTickerUi>> = db.financeTickerDao().observeAll()
        .map { rows -> rows.map { it.toUi() } }
        .stateIn(viewModelScope, WhileUiSubscribed, emptyList())

    private val _searchResults = MutableStateFlow<List<TickerSearchUi>>(emptyList())
    val searchResults: StateFlow<List<TickerSearchUi>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _searchError = MutableStateFlow<LoadError?>(null)
    val searchError: StateFlow<LoadError?> = _searchError.asStateFlow()

    private var searchJob: Job? = null

    fun searchTickers(query: String) {
        val clean = query.trim()
        searchJob?.cancel()
        _searchError.value = null
        if (clean.isBlank()) {
            searchJob = null
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        _isSearching.value = true
        searchJob = viewModelScope.launch(io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val result = YahooFinanceClient.searchTickersResult(clean)
                _searchResults.value = (result as? ApiResult.Success)?.data?.map { it.toUi() }.orEmpty()
                _searchError.value = result.toLoadError()
            } finally {
                if (searchJob === thisJob) _isSearching.value = false
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        searchJob = null
        _searchResults.value = emptyList()
        _searchError.value = null
        _isSearching.value = false
    }

    fun addTicker(symbol: String, name: String) {
        viewModelScope.launch(io) {
            val clean = symbol.trim().uppercase(Locale.ROOT)
            if (clean.isBlank()) return@launch
            db.financeTickerDao().upsert(FinanceTickerEntity(symbol = clean, displayName = name.ifBlank { clean }))
            EngineScheduler.syncAllSchedules(container.appContext, container = container)
        }
    }

    fun removeTicker(symbol: String) {
        viewModelScope.launch(io) {
            db.financeTickerDao().deleteBySymbol(symbol)
            EngineScheduler.syncAllSchedules(container.appContext, container = container)
        }
    }
}
