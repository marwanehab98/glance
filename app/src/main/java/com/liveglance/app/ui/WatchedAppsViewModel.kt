package com.liveglance.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.ui.model.InstalledAppInfo
import com.liveglance.app.ui.model.WatchedAppUi
import com.liveglance.app.ui.model.toUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * NavBackStackEntry-scoped ViewModel for [GlanceRoute.WatchedApps] (#11 Food, #12 Packages,
 * #16 Airline). Each instance is bound to exactly one [category] so toggles never leak across categories.
 */
class WatchedAppsViewModel(
    private val container: AppContainer,
    val category: WatchedAppCategory
) : ViewModel() {

    private val db = container.db
    private val io = container.dispatchers.io

    val module: FeatureModule = when (category) {
        WatchedAppCategory.FOOD -> FeatureModule.FOOD_ORDERS
        WatchedAppCategory.PACKAGE -> FeatureModule.PACKAGE_DELIVERY
        WatchedAppCategory.AIRLINE -> FeatureModule.TRAVEL
    }

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    val watchedApps: StateFlow<List<WatchedAppUi>> = db.watchedAppDao().observeAll()
        .map { rows -> rows.filter { it.category == category.key }.map { it.toUi() } }
        .stateIn(viewModelScope, WhileUiSubscribed, emptyList())

    val dismissOriginal: StateFlow<Boolean> = container.preferencesStore.settingsFlow
        .map { it.shouldDismissOriginal(module) }
        .stateIn(viewModelScope, WhileUiSubscribed, false)

    val activeLlmModelName: StateFlow<String?> = activeLlmModelNameFlow(container)
        .stateIn(viewModelScope, WhileUiSubscribed, null)

    fun loadInstalledApps() {
        viewModelScope.launch(io) {
            val appContext = container.appContext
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

    fun toggleWatchedApp(packageName: String, label: String, currentlyWatched: Boolean) {
        viewModelScope.launch(io) {
            if (currentlyWatched) {
                db.watchedAppDao().deleteByPackageAndCategory(packageName, category.key)
                // Learned templates (and their sample text) are private to a watched app; drop them on unwatch
                container.ruleCache.deleteForApp(packageName, category.key)
            } else {
                db.watchedAppDao().upsert(WatchedAppEntity(packageName, label, category.key))
            }
        }
    }

    fun setDismissOriginal(dismiss: Boolean) {
        viewModelScope.launch(io) { container.preferencesStore.setDismissOriginal(module, dismiss) }
    }
}
