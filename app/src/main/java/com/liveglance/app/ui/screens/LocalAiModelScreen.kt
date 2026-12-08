package com.liveglance.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.engine.ai.InstalledLlmModel
import com.liveglance.app.engine.ai.LlmBackendPreference
import com.liveglance.app.engine.ai.LlmDownloadState
import com.liveglance.app.engine.ai.LlmEngineStatus
import com.liveglance.app.engine.ai.LocalLlmCatalog
import com.liveglance.app.engine.ai.LocalLlmModelSpec
import com.liveglance.app.engine.ai.formatBytes
import com.liveglance.app.ui.components.ExpressiveFilterChip
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.model.RuleCacheSummary
import com.liveglance.app.ui.theme.glanceCardBackground

private const val PROGRESS_CARD_ALPHA = 0.45f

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
    onBack: () -> Unit,
    ruleCacheEnabled: Boolean = true,
    ruleCacheSummary: RuleCacheSummary = RuleCacheSummary(),
    onToggleRuleCache: (Boolean) -> Unit = {},
    onOpenLearnedRules: () -> Unit = {}
) {
    val currentRefreshInstalled by rememberUpdatedState(onRefreshInstalled)
    LaunchedEffect(Unit) { currentRefreshInstalled() }

    val installedById = remember(installedModels) { installedModels.associateBy { it.id } }
    val customModels = remember(installedModels) { installedModels.filter { it.isCustom } }
    val isBusyDownloading = downloadState is LlmDownloadState.Downloading || downloadState is LlmDownloadState.Importing

    PredictiveBackDetailScaffold(title = stringResource(R.string.local_ai_title), onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "engine_status", contentType = "summary") {
                EngineStatusCard(
                    activeInstalled = installedById[selectedModelId],
                    engineStatus = engineStatus,
                    onWarmUp = onWarmUp,
                    onUnload = onUnload,
                    onOpenSandbox = onOpenSandbox
                )
            }

            // Active download / import / error card
            when (downloadState) {
                is LlmDownloadState.Downloading -> item(key = "dl_progress", contentType = "progress") {
                    DownloadProgressCard(downloadState, onCancelDownload)
                }
                is LlmDownloadState.Importing -> item(key = "dl_importing", contentType = "progress") {
                    ImportProgressCard(downloadState.fileName)
                }
                is LlmDownloadState.Error -> item(key = "dl_error", contentType = "error") {
                    DownloadErrorCard(downloadState.message, onDismissDownloadError)
                }
                LlmDownloadState.Idle -> Unit
            }

            item(key = "sec_presets", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.local_ai_presets_header))
            }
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
                    title = stringResource(R.string.dot_separated_pair, spec.displayName, spec.sizeLabel),
                    subtitle = stringResource(R.string.dot_separated_pair, spec.subtitle, spec.license),
                    icon = if (isSelected) Icons.Rounded.CheckCircle else GlanceIcons.Memory,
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
                                        text = stringResource(R.string.local_ai_active),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = { onDeleteModel(spec.id) }) {
                                    Icon(GlanceIcons.DeleteOutline, contentDescription = stringResource(R.string.local_ai_delete_model))
                                }
                            }
                        } else {
                            IconButton(
                                onClick = { onDownloadPreset(spec) },
                                enabled = !isBusyDownloading
                            ) {
                                Icon(
                                    GlanceIcons.Download,
                                    contentDescription = stringResource(R.string.local_ai_download_model, spec.displayName)
                                )
                            }
                        }
                    }
                )
            }

            if (customModels.isNotEmpty()) {
                item(key = "sec_custom", contentType = "section_label") {
                    ExpressiveSectionLabel(stringResource(R.string.local_ai_imported_header))
                }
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
                        subtitle = stringResource(R.string.local_ai_custom_subtitle, formatBytes(m.sizeBytes)),
                        icon = if (isSelected) Icons.Rounded.CheckCircle else GlanceIcons.Memory,
                        selected = isSelected,
                        onClick = { onSelectModel(m.id) },
                        trailing = {
                            IconButton(onClick = { onDeleteModel(m.id) }) {
                                Icon(GlanceIcons.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    )
                }
            }

            item(key = "import_local", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = stringResource(R.string.local_ai_import_title),
                    subtitle = stringResource(R.string.local_ai_import_subtitle),
                    icon = GlanceIcons.FolderOpen,
                    useTertiaryBadge = true,
                    onClick = { if (!isBusyDownloading) onImportLocalFile() }
                )
            }

            item(key = "sec_rule_cache", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.local_ai_rule_cache_header))
            }
            item(key = "rule_cache_toggle", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.TOP,
                    title = stringResource(R.string.local_ai_rule_cache_toggle_title),
                    subtitle = stringResource(R.string.local_ai_rule_cache_toggle_subtitle),
                    icon = GlanceIcons.Timer,
                    selected = ruleCacheEnabled,
                    onClick = { onToggleRuleCache(!ruleCacheEnabled) },
                    trailing = {
                        ExpressiveSwitch(checked = ruleCacheEnabled, onCheckedChange = onToggleRuleCache)
                    }
                )
            }
            item(key = "learned_rules", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.BOTTOM,
                    title = stringResource(R.string.local_ai_learned_rules_title),
                    subtitle = if (ruleCacheSummary.ruleCount == 0) {
                        stringResource(R.string.local_ai_learned_rules_empty)
                    } else {
                        val hits = ruleCacheSummary.totalHits.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        pluralStringResource(R.plurals.local_ai_learned_rules_hits, hits, hits)
                    },
                    icon = GlanceIcons.ReceiptLong,
                    useTertiaryBadge = true,
                    badgeText = ruleCacheSummary.ruleCount.toString(),
                    onClick = onOpenLearnedRules,
                    trailing = {
                        Icon(GlanceIcons.ChevronRight, contentDescription = null)
                    }
                )
            }

            item(key = "sec_backend", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.local_ai_backend_header))
            }
            item(key = "backend_chips", contentType = "chips") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LlmBackendPreference.entries.forEach { pref ->
                        ExpressiveFilterChip(
                            label = stringResource(pref.labelRes),
                            selected = backendPreference == pref,
                            onClick = { onSelectBackend(pref) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineStatusCard(
    activeInstalled: InstalledLlmModel?,
    engineStatus: LlmEngineStatus,
    onWarmUp: () -> Unit,
    onUnload: () -> Unit,
    onOpenSandbox: () -> Unit
) {
    val statusTitle = when (engineStatus) {
        is LlmEngineStatus.Ready -> stringResource(R.string.local_ai_status_ready, engineStatus.modelName, engineStatus.backendName)
        is LlmEngineStatus.Loading -> stringResource(R.string.local_ai_status_loading, engineStatus.modelName)
        is LlmEngineStatus.Error -> stringResource(R.string.local_ai_status_error)
        LlmEngineStatus.Unloaded -> activeInstalled?.let { stringResource(R.string.local_ai_status_on_disk, it.displayName) }
            ?: stringResource(R.string.local_ai_status_none)
    }
    val statusSub = when (engineStatus) {
        is LlmEngineStatus.Ready -> stringResource(R.string.local_ai_sub_ready)
        is LlmEngineStatus.Loading -> stringResource(R.string.local_ai_sub_loading)
        is LlmEngineStatus.Error -> engineStatus.message
        LlmEngineStatus.Unloaded -> stringResource(
            if (activeInstalled != null) R.string.local_ai_sub_on_disk else R.string.local_ai_sub_none
        )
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
                    imageVector = GlanceIcons.AutoAwesome,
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
                        ) { Text(stringResource(R.string.local_ai_unload)) }
                    } else {
                        FilledTonalButton(
                            onClick = onWarmUp,
                            enabled = engineStatus !is LlmEngineStatus.Loading,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.local_ai_warm_up)) }
                    }
                    Button(
                        onClick = onOpenSandbox,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.local_ai_test_sandbox)) }
                }
            }
        }
    }
}

@Composable
private fun DownloadProgressCard(state: LlmDownloadState.Downloading, onCancel: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = PROGRESS_CARD_ALPHA),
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
                    text = stringResource(R.string.local_ai_downloading, state.modelName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onCancel) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.local_ai_cancel_download))
                }
            }
            LinearProgressIndicator(
                progress = { state.progressFraction },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = stringResource(
                    R.string.local_ai_download_progress,
                    formatBytes(state.bytesDownloaded),
                    formatBytes(state.totalBytes),
                    (state.progressFraction * 100).toInt()
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ImportProgressCard(fileName: String) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = PROGRESS_CARD_ALPHA),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.local_ai_importing, fileName),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun DownloadErrorCard(message: String, onDismiss: () -> Unit) {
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
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_dismiss))
            }
        }
    }
}
