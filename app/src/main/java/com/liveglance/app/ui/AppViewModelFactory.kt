package com.liveglance.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.engine.ai.LocalLlmModelManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine

/** Shared `stateIn` policy: keep upstream alive for 5s across configuration changes. */
internal val WhileUiSubscribed: SharingStarted = SharingStarted.WhileSubscribed(5_000)

/**
 * Single manual-DI ViewModel factory. The Activity-scoped shell and every
 * NavBackStackEntry-scoped feature ViewModel resolve their dependencies from [container].
 */
class AppViewModelFactory(
    private val container: AppContainer,
    private val watchedAppCategory: WatchedAppCategory = WatchedAppCategory.FOOD
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        MainViewModel::class.java -> MainViewModel(container)
        SportsConfigViewModel::class.java -> SportsConfigViewModel(container)
        FinanceConfigViewModel::class.java -> FinanceConfigViewModel(container)
        WatchedAppsViewModel::class.java -> WatchedAppsViewModel(container, watchedAppCategory)
        FlightTrackerViewModel::class.java -> FlightTrackerViewModel(container)
        LocalAiViewModel::class.java -> LocalAiViewModel(container)
        LearnedRulesViewModel::class.java -> LearnedRulesViewModel(container)
        FlashlightViewModel::class.java -> FlashlightViewModel(container)
        else -> throw IllegalArgumentException("Unknown ViewModel class ${modelClass.name}")
    } as T
}

/** Display name of the currently selected, installed on-device LLM (or null when none is usable). */
internal fun activeLlmModelNameFlow(container: AppContainer): Flow<String?> =
    combine(LocalLlmModelManager.installedModels, container.preferencesStore.settingsFlow) { models, settings ->
        models.firstOrNull { it.id == settings.selectedLlmModelId }?.displayName
    }
