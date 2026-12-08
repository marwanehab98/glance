package com.liveglance.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.R
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.ui.model.NotificationRuleUi
import com.liveglance.app.ui.model.toUi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * NavBackStackEntry-scoped ViewModel for [GlanceRoute.LearnedRules] and the rule-cache toggle on
 * [GlanceRoute.LocalAiModel]. All writes go through the shared `NotificationRuleCache` so its
 * in-memory compiled patterns are invalidated together with Room.
 */
class LearnedRulesViewModel(private val container: AppContainer) : ViewModel() {

    private val io = container.dispatchers.io
    private val cache = container.ruleCache

    val ruleCacheEnabled: StateFlow<Boolean> = container.preferencesStore.settingsFlow
        .map { it.llmRuleCacheEnabled }
        .stateIn(viewModelScope, WhileUiSubscribed, true)

    val rules: StateFlow<List<NotificationRuleUi>> = cache.observeRules()
        .map { rows -> rows.map { it.toUi() } }
        .stateIn(viewModelScope, WhileUiSubscribed, emptyList())

    fun setRuleCacheEnabled(enabled: Boolean) {
        viewModelScope.launch(io) { container.preferencesStore.setLlmRuleCacheEnabled(enabled) }
    }

    fun setRuleEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch(io) { cache.setEnabled(id, enabled) }
    }

    fun deleteRule(id: Long) {
        viewModelScope.launch(io) { cache.deleteRule(id) }
    }

    fun clearAllRules() {
        viewModelScope.launch(io) {
            cache.clearAll()
            container.bannerBus.emit(container.appContext.getString(R.string.banner_learned_rules_cleared))
        }
    }
}
