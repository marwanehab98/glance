package com.liveglance.app.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.R
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.engine.ai.InstalledLlmModel
import com.liveglance.app.engine.ai.LlmBackendPreference
import com.liveglance.app.engine.ai.LlmClassificationResult
import com.liveglance.app.engine.ai.LlmDownloadState
import com.liveglance.app.engine.ai.LlmEngineStatus
import com.liveglance.app.engine.ai.LocalLlmModelManager
import com.liveglance.app.engine.ai.LocalLlmModelSpec
import com.liveglance.app.engine.ai.LocalLlmNotificationClassifier
import com.liveglance.app.engine.ai.NotificationClassificationInput
import com.liveglance.app.engine.ai.NotificationRuleCache
import com.liveglance.app.ui.model.RuleCacheSummary
import com.liveglance.app.ui.model.toRuleCacheSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * NavBackStackEntry-scoped ViewModel for [GlanceRoute.LocalAiModel] and [GlanceRoute.TestParser]
 * (on-device LiteRT-LM model management and the classification sandbox). Snackbar messages are
 * routed through the shared `AppBannerBus` so they surface in `LiveGlanceRoot`.
 */
class LocalAiViewModel(private val container: AppContainer) : ViewModel() {

    private val appContext = container.appContext
    private val io = container.dispatchers.io
    private val prefs = container.preferencesStore

    val selectedModelId: StateFlow<String> = prefs.settingsFlow
        .map { it.selectedLlmModelId }
        .stateIn(viewModelScope, WhileUiSubscribed, "")

    val backendPreference: StateFlow<LlmBackendPreference> = prefs.settingsFlow
        .map { LlmBackendPreference.fromKey(it.llmBackendPreference) }
        .stateIn(viewModelScope, WhileUiSubscribed, LlmBackendPreference.AUTO)

    val ruleCacheEnabled: StateFlow<Boolean> = prefs.settingsFlow
        .map { it.llmRuleCacheEnabled }
        .stateIn(viewModelScope, WhileUiSubscribed, true)

    val learnedRulesSummary: StateFlow<RuleCacheSummary> = container.ruleCache.observeRules()
        .map { it.toRuleCacheSummary() }
        .stateIn(viewModelScope, WhileUiSubscribed, RuleCacheSummary())

    val activeModelName: StateFlow<String?> = activeLlmModelNameFlow(container)
        .stateIn(viewModelScope, WhileUiSubscribed, null)

    val installedModels: StateFlow<List<InstalledLlmModel>> = LocalLlmModelManager.installedModels
    val downloadState: StateFlow<LlmDownloadState> = LocalLlmModelManager.downloadState
    val engineStatus: StateFlow<LlmEngineStatus> = LocalLlmNotificationClassifier.engineStatus

    private val _testResult = MutableStateFlow<LlmClassificationResult?>(null)
    val testResult: StateFlow<LlmClassificationResult?> = _testResult.asStateFlow()

    private val _isTesting = MutableStateFlow(false)
    val isTesting: StateFlow<Boolean> = _isTesting.asStateFlow()

    private var testJob: Job? = null

    private fun banner(message: String) = container.bannerBus.emit(message)

    fun refreshInstalled() {
        viewModelScope.launch(io) { LocalLlmModelManager.refreshInstalled(appContext) }
    }

    fun download(spec: LocalLlmModelSpec) {
        LocalLlmModelManager.clearDownloadError()
        LocalLlmModelManager.startDownload(appContext, spec)
    }

    fun cancelDownload() = LocalLlmModelManager.cancelDownload(appContext)

    fun dismissDownloadError() = LocalLlmModelManager.clearDownloadError()

    fun importModel(uri: Uri) {
        LocalLlmModelManager.clearDownloadError()
        LocalLlmModelManager.importLocalModel(appContext, uri) { result ->
            result.onSuccess { imported ->
                banner(appContext.getString(R.string.banner_model_imported, imported.displayName))
            }.onFailure { err ->
                banner(err.message ?: appContext.getString(R.string.banner_model_import_failed))
            }
        }
    }

    fun selectModel(modelId: String) {
        viewModelScope.launch(io) {
            prefs.setSelectedLlmModelId(modelId)
            LocalLlmNotificationClassifier.unload()
        }
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch(io) {
            LocalLlmModelManager.deleteModel(appContext, modelId)
            banner(appContext.getString(R.string.banner_model_removed))
        }
    }

    fun selectBackend(pref: LlmBackendPreference) {
        viewModelScope.launch(io) {
            prefs.setLlmBackendPreference(pref.key)
            LocalLlmNotificationClassifier.unload()
        }
    }

    fun warmUp() {
        viewModelScope.launch(io) {
            val ok = LocalLlmNotificationClassifier.warmUp(appContext)
            banner(appContext.getString(if (ok) R.string.banner_model_loaded else R.string.banner_model_load_failed))
        }
    }

    fun unload() {
        viewModelScope.launch(io) {
            LocalLlmNotificationClassifier.unload()
            banner(appContext.getString(R.string.banner_model_unloaded))
        }
    }

    fun runTestClassification(
        category: String,
        appName: String,
        title: String,
        body: String,
        channelName: String = "",
        hasBigPicture: Boolean = false,
        useRuleCache: Boolean = true
    ) {
        testJob?.cancel()
        _isTesting.value = true
        _testResult.value = null
        testJob = viewModelScope.launch(io) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val resolvedAppName = appName.ifBlank { "TestApp" }
                val res = LocalLlmNotificationClassifier.classify(
                    context = appContext,
                    input = NotificationClassificationInput(
                        category = category,
                        appName = resolvedAppName,
                        title = title,
                        body = body,
                        channelName = channelName.takeIf { it.isNotBlank() },
                        hasBigPicture = hasBigPicture,
                        // Sandbox rules live under a virtual namespace so they never affect real installed apps
                        packageName = if (useRuleCache) NotificationRuleCache.sandboxPackageName(resolvedAppName) else ""
                    ),
                    useRuleCache = useRuleCache,
                    persistLearnedRule = useRuleCache
                )
                _testResult.value = res
                if (res == null) banner(appContext.getString(R.string.banner_model_required))
            } finally {
                if (testJob === thisJob) _isTesting.value = false
            }
        }
    }
}
