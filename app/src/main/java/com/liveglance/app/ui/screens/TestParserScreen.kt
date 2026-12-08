package com.liveglance.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.engine.ai.LlmClassificationResult
import com.liveglance.app.engine.ai.LlmEngineStatus
import com.liveglance.app.ui.TestUpdateStyle
import com.liveglance.app.ui.components.ExpressiveFilterChip
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition

/** Built-in sample notifications (sample payload text intentionally stays in its source language). */
private enum class SandboxPreset(
    @param:StringRes val labelRes: Int,
    val mode: WatchedAppCategory,
    val appName: String,
    val title: String,
    val channel: String,
    val body: String
) {
    TALABAT_PROMO(
        R.string.sandbox_preset_talabat,
        WatchedAppCategory.FOOD,
        appName = "talabat",
        title = "talabat",
        channel = "",
        body = "Get EGP 300 off when you pay with your Banque Misr credit card on talabat Mart, delivered to your door in just 15 minutes."
    ),
    ARABIC_DELIVERY(
        R.string.sandbox_preset_arabic,
        WatchedAppCategory.FOOD,
        appName = "Instashop",
        title = "Instashop",
        channel = "Order Updates",
        body = "المندوب في الطريق إليك خلال 15 دقيقة"
    ),
    AMAZON_PACKAGE(
        R.string.sandbox_preset_amazon,
        WatchedAppCategory.PACKAGE,
        appName = "Amazon Egypt",
        title = "Out for delivery",
        channel = "Shipment Tracking",
        body = "Your package is out for delivery and arriving today."
    ),
    EGYPTAIR_FLIGHT(
        R.string.sandbox_preset_egyptair,
        WatchedAppCategory.AIRLINE,
        appName = "EgyptAir",
        title = "EgyptAir MS777",
        channel = "Flight Alerts",
        body = "Now boarding at Gate B12 Terminal 3."
    )
}

@StringRes
private fun WatchedAppCategory.sandboxLabelRes(): Int = when (this) {
    WatchedAppCategory.FOOD -> R.string.sandbox_mode_food
    WatchedAppCategory.PACKAGE -> R.string.sandbox_mode_package
    WatchedAppCategory.AIRLINE -> R.string.sandbox_mode_airline
}

@Composable
fun TestParserScreen(
    activeLlmModelName: String?,
    llmEngineStatus: LlmEngineStatus,
    llmTestResult: LlmClassificationResult?,
    isTestingLlm: Boolean,
    onRunLlmTest: (
        category: String,
        appName: String,
        title: String,
        body: String,
        channelName: String,
        hasBigPicture: Boolean
    ) -> Unit,
    onOpenLocalAiModel: () -> Unit,
    onSendTest: (TestUpdateStyle) -> Unit,
    onBack: () -> Unit
) {
    val initial = SandboxPreset.TALABAT_PROMO
    var sampleApp by rememberSaveable { mutableStateOf(initial.appName) }
    var sampleTitle by rememberSaveable { mutableStateOf(initial.title) }
    var sampleBody by rememberSaveable { mutableStateOf(initial.body) }
    var sampleChannel by rememberSaveable { mutableStateOf(initial.channel) }
    var mode by rememberSaveable { mutableStateOf(initial.mode) }

    PredictiveBackDetailScaffold(title = stringResource(R.string.sandbox_title), onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "active_model", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = if (activeLlmModelName != null) {
                        stringResource(R.string.sandbox_active_model, activeLlmModelName)
                    } else {
                        stringResource(R.string.sandbox_no_model)
                    },
                    subtitle = when (llmEngineStatus) {
                        is LlmEngineStatus.Ready -> stringResource(R.string.sandbox_status_ready, llmEngineStatus.backendName)
                        is LlmEngineStatus.Loading -> stringResource(R.string.sandbox_status_loading, llmEngineStatus.modelName)
                        is LlmEngineStatus.Error -> llmEngineStatus.message
                        LlmEngineStatus.Unloaded -> stringResource(
                            if (activeLlmModelName != null) R.string.sandbox_status_unloaded else R.string.sandbox_status_install
                        )
                    },
                    icon = GlanceIcons.AutoAwesome,
                    selected = activeLlmModelName != null,
                    onClick = onOpenLocalAiModel,
                    badgeText = stringResource(if (activeLlmModelName != null) R.string.badge_manage else R.string.badge_install)
                )
            }

            item(key = "preset_chips", contentType = "chips") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SandboxPreset.entries.forEach { preset ->
                        ExpressiveFilterChip(
                            label = stringResource(preset.labelRes),
                            selected = mode == preset.mode && sampleBody == preset.body,
                            onClick = {
                                mode = preset.mode
                                sampleApp = preset.appName
                                sampleTitle = preset.title
                                sampleChannel = preset.channel
                                sampleBody = preset.body
                            }
                        )
                    }
                }
            }

            item(key = "mode_chips", contentType = "chips") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WatchedAppCategory.entries.forEach { m ->
                        ExpressiveFilterChip(
                            label = stringResource(m.sandboxLabelRes()),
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
                    label = { Text(stringResource(R.string.sandbox_field_title)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "field_body", contentType = "field") {
                OutlinedTextField(
                    value = sampleBody,
                    onValueChange = { sampleBody = it },
                    label = { Text(stringResource(R.string.sandbox_field_body)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "field_channel", contentType = "field") {
                OutlinedTextField(
                    value = sampleChannel,
                    onValueChange = { sampleChannel = it },
                    label = { Text(stringResource(R.string.sandbox_field_channel)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item(key = "btn_classify", contentType = "action") {
                Button(
                    onClick = { onRunLlmTest(mode.key, sampleApp, sampleTitle, sampleBody, sampleChannel, false) },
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
                        Text(stringResource(R.string.sandbox_running))
                    } else {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(
                                R.string.sandbox_classify_with,
                                activeLlmModelName ?: stringResource(R.string.sandbox_on_device_ai)
                            )
                        )
                    }
                }
            }

            if (llmTestResult != null) {
                item(key = "llm_result", contentType = "result") {
                    LlmResultRow(llmTestResult)
                }
            }

            item(key = "btn_preview", contentType = "action") {
                FilledTonalButton(
                    onClick = {
                        onSendTest(if (mode == WatchedAppCategory.AIRLINE) TestUpdateStyle.METRIC else TestUpdateStyle.PROGRESS)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.sandbox_fire_preview))
                }
            }
        }
    }
}

@Composable
private fun LlmResultRow(result: LlmClassificationResult) {
    val verdict = if (result.isLiveUpdate) {
        buildList {
            add(stringResource(R.string.sandbox_verdict_promote, result.stage))
            result.etaMinutes?.let { add(stringResource(R.string.sandbox_verdict_eta, it)) }
            result.flightNumber?.let { add(stringResource(R.string.sandbox_verdict_flight, it)) }
            result.gate?.let { add(stringResource(R.string.sandbox_verdict_gate, it)) }
        }.joinToString(separator = stringResource(R.string.dot_separator))
    } else {
        stringResource(R.string.sandbox_verdict_ignored)
    }
    val latency = stringResource(
        R.string.sandbox_latency,
        result.latencyMs,
        result.backendUsed.ifBlank { stringResource(R.string.sandbox_on_device) }
    )
    val detail = if (result.reason.isNotBlank()) "${result.reason}\n$latency" else latency
    ExpressiveGroupedRow(
        position = GroupPosition.SINGLE,
        title = verdict,
        subtitle = detail,
        icon = if (result.isLiveUpdate) Icons.Rounded.CheckCircle else GlanceIcons.BugReport,
        selected = result.isLiveUpdate,
        useTertiaryBadge = !result.isLiveUpdate
    )
}
