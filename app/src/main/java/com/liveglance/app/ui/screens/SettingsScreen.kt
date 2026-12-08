package com.liveglance.app.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.engine.ai.LlmDownloadState
import com.liveglance.app.engine.ai.formatBytes
import com.liveglance.app.ui.TestUpdateStyle
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveScreenHeader
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.theme.glancePageBackground

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    readiness: SystemReadiness,
    activeLlmModelName: String?,
    llmDownloadState: LlmDownloadState,
    onOpenLocalAiModel: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onOpenPromotedSettings: () -> Unit,
    onOpenListenerSettings: () -> Unit,
    onRequestCalendar: () -> Unit,
    onRequestLocation: () -> Unit,
    onRequestBluetooth: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onToggleDismissOriginal: (FeatureModule, Boolean) -> Unit,
    onToggleFahrenheit: (Boolean) -> Unit,
    onSetAqiThreshold: (Int) -> Unit,
    onSetFinanceThreshold: (Double) -> Unit,
    onSetCalendarLead: (Int) -> Unit,
    onSetLocalBedtime: (Boolean, Int, Int) -> Unit,
    onSetWeatherApiKey: (String) -> Unit,
    onSendTest: (TestUpdateStyle) -> Unit,
    onOpenTestParser: () -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    var editingWeatherKey by rememberSaveable { mutableStateOf(false) }
    var showApiKeyPlaintext by rememberSaveable { mutableStateOf(false) }
    var showBedtimePicker by rememberSaveable { mutableStateOf(false) }
    val apiKeyState = rememberTextFieldState(initialText = settings.weatherApiKey)

    if (editingWeatherKey) {
        AlertDialog(
            onDismissRequest = {
                editingWeatherKey = false
                showApiKeyPlaintext = false
            },
            title = { Text(stringResource(R.string.settings_api_dialog_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.settings_api_dialog_body),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedSecureTextField(
                        state = apiKeyState,
                        label = { Text(stringResource(R.string.settings_api_field)) },
                        textObfuscationMode = if (showApiKeyPlaintext) {
                            TextObfuscationMode.Visible
                        } else {
                            TextObfuscationMode.RevealLastTyped
                        },
                        trailingIcon = {
                            IconButton(onClick = { showApiKeyPlaintext = !showApiKeyPlaintext }) {
                                Icon(
                                    imageVector = if (showApiKeyPlaintext) {
                                        GlanceIcons.VisibilityOff
                                    } else {
                                        GlanceIcons.Visibility
                                    },
                                    contentDescription = stringResource(if (showApiKeyPlaintext) R.string.settings_api_hide else R.string.settings_api_show)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetWeatherApiKey(apiKeyState.text.toString())
                    editingWeatherKey = false
                    showApiKeyPlaintext = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    editingWeatherKey = false
                    showApiKeyPlaintext = false
                }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showBedtimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = settings.localBedtimeHour,
            initialMinute = settings.localBedtimeMinute,
            is24Hour = DateFormat.is24HourFormat(context)
        )
        AlertDialog(
            onDismissRequest = { showBedtimePicker = false },
            title = { Text(stringResource(R.string.settings_bedtime_title)) },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(onClick = {
                    onSetLocalBedtime(true, timePickerState.hour, timePickerState.minute)
                    showBedtimePicker = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showBedtimePicker = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(glancePageBackground()),
        contentPadding = PaddingValues(
            start = 18.dp + cutoutPadding.calculateStartPadding(layoutDirection),
            end = 18.dp + cutoutPadding.calculateEndPadding(layoutDirection),
            top = statusTop + 6.dp,
            bottom = navBottom + 116.dp
        ),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        item(key = "header", contentType = "header") { ExpressiveScreenHeader(title = stringResource(R.string.tab_settings)) }

        // Group 1: Live Updates & Permissions
        item(key = "sec_security", contentType = "section_label") { ExpressiveSectionLabel(stringResource(R.string.settings_section_security)) }

        item(key = "perm_promoted", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = stringResource(R.string.settings_promoted_title),
                subtitle = stringResource(
                    if (readiness.promotedLiveUpdatesAllowed) R.string.settings_promoted_on else R.string.settings_promoted_off
                ),
                icon = GlanceIcons.AutoAwesome,
                selected = readiness.promotedLiveUpdatesAllowed,
                onClick = onOpenPromotedSettings,
                trailing = {
                    Icon(
                        imageVector = if (readiness.promotedLiveUpdatesAllowed) {
                            Icons.Rounded.CheckCircle
                        } else {
                            GlanceIcons.OpenInNew
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            )
        }

        item(key = "perm_notif", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_notif_title),
                subtitle = stringResource(if (readiness.postNotificationsGranted) R.string.settings_granted else R.string.settings_notif_required),
                icon = GlanceIcons.NotificationsActive,
                useTertiaryBadge = true,
                onClick = onRequestPostNotifications,
                badgeText = grantBadge(readiness.postNotificationsGranted)
            )
        }

        item(key = "perm_aapm", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = stringResource(R.string.settings_aapm_title),
                subtitle = stringResource(
                    if (readiness.advancedProtectionEnabled) R.string.settings_aapm_on else R.string.settings_aapm_off
                ),
                icon = GlanceIcons.Shield,
                badgeText = stringResource(R.string.badge_safe)
            )
        }

        // Group 2: Feature Permissions
        item(key = "sec_module_perms", contentType = "section_label") { ExpressiveSectionLabel(stringResource(R.string.settings_section_module_perms)) }

        item(key = "perm_listener", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = stringResource(R.string.settings_listener_title),
                subtitle = stringResource(
                    if (readiness.notificationListenerEnabled) R.string.settings_listener_on else R.string.settings_listener_off
                ),
                icon = Icons.Rounded.Notifications,
                onClick = onOpenListenerSettings,
                trailing = {
                    Icon(GlanceIcons.OpenInNew, contentDescription = null)
                }
            )
        }

        item(key = "perm_calendar", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_calendar_title),
                subtitle = stringResource(if (readiness.calendarGranted) R.string.settings_calendar_on else R.string.settings_calendar_off),
                icon = GlanceIcons.CalendarMonth,
                useTertiaryBadge = true,
                onClick = onRequestCalendar,
                badgeText = grantBadge(readiness.calendarGranted)
            )
        }

        item(key = "perm_location", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_location_title),
                subtitle = stringResource(if (readiness.coarseLocationGranted) R.string.settings_location_on else R.string.settings_location_off),
                icon = Icons.Rounded.LocationOn,
                onClick = onRequestLocation,
                badgeText = grantBadge(readiness.coarseLocationGranted)
            )
        }

        item(key = "perm_bluetooth", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_bluetooth_title),
                subtitle = stringResource(if (readiness.bluetoothConnectGranted) R.string.settings_bluetooth_on else R.string.settings_bluetooth_off),
                icon = GlanceIcons.Bluetooth,
                useTertiaryBadge = true,
                onClick = onRequestBluetooth,
                badgeText = grantBadge(readiness.bluetoothConnectGranted)
            )
        }

        item(key = "perm_exact_alarm", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = stringResource(R.string.settings_alarms_title),
                subtitle = stringResource(if (readiness.exactAlarmsAllowed) R.string.settings_alarms_on else R.string.settings_alarms_off),
                icon = GlanceIcons.Alarm,
                onClick = onOpenExactAlarmSettings,
                trailing = { Icon(GlanceIcons.OpenInNew, contentDescription = null) }
            )
        }

        // Group 2b: On-device AI parser (LiteRT-LM)
        item(key = "sec_ai", contentType = "section_label") { ExpressiveSectionLabel(stringResource(R.string.settings_section_ai)) }

        item(key = "ai_model_row", contentType = "row") {
            val aiSubtitle = when (val dl = llmDownloadState) {
                is LlmDownloadState.Downloading -> {
                    val pct = (dl.progressFraction * 100).toInt()
                    stringResource(R.string.settings_ai_downloading, dl.modelName, pct, formatBytes(dl.bytesDownloaded), formatBytes(dl.totalBytes))
                }
                is LlmDownloadState.Importing -> stringResource(R.string.local_ai_importing, dl.fileName)
                is LlmDownloadState.Error -> dl.message
                LlmDownloadState.Idle -> if (activeLlmModelName != null) {
                    stringResource(R.string.settings_ai_active, activeLlmModelName)
                } else {
                    stringResource(R.string.settings_ai_none)
                }
            }
            val aiBadge = when (llmDownloadState) {
                is LlmDownloadState.Downloading -> stringResource(R.string.flashlight_percent, (llmDownloadState.progressFraction * 100).toInt())
                is LlmDownloadState.Importing -> stringResource(R.string.ellipsis)
                else -> stringResource(if (activeLlmModelName != null) R.string.badge_ready else R.string.badge_setup)
            }
            ExpressiveGroupedRow(
                position = GroupPosition.SINGLE,
                title = stringResource(R.string.settings_ai_title),
                subtitle = aiSubtitle,
                icon = GlanceIcons.AutoAwesome,
                selected = activeLlmModelName != null,
                onClick = onOpenLocalAiModel,
                badgeText = aiBadge
            )
        }

        // Group 3: Preferences
        item(key = "sec_prefs", contentType = "section_label") { ExpressiveSectionLabel(stringResource(R.string.settings_section_prefs)) }

        item(key = "pref_temp", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = stringResource(R.string.settings_fahrenheit_title),
                subtitle = stringResource(if (settings.useFahrenheit) R.string.settings_fahrenheit_on else R.string.settings_fahrenheit_off),
                icon = GlanceIcons.Thermostat,
                useTertiaryBadge = true,
                trailing = {
                    ExpressiveSwitch(checked = settings.useFahrenheit, onCheckedChange = onToggleFahrenheit)
                }
            )
        }

        item(key = "pref_aqi", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_aqi_title),
                subtitle = stringResource(R.string.settings_aqi_subtitle, settings.aqiThreshold),
                icon = GlanceIcons.Air,
                onClick = {
                    val next = when (settings.aqiThreshold) {
                        100 -> 125
                        125 -> 150
                        else -> 100
                    }
                    onSetAqiThreshold(next)
                },
                badgeText = settings.aqiThreshold.toString()
            )
        }

        item(key = "pref_finance", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_finance_title),
                subtitle = stringResource(R.string.settings_finance_subtitle, settings.financeMoveThresholdPercent.toString()),
                icon = GlanceIcons.Timer,
                useTertiaryBadge = true,
                onClick = {
                    val next = when (settings.financeMoveThresholdPercent) {
                        2.0 -> 3.0
                        3.0 -> 5.0
                        else -> 2.0
                    }
                    onSetFinanceThreshold(next)
                },
                badgeText = stringResource(R.string.settings_finance_badge, settings.financeMoveThresholdPercent.toString())
            )
        }

        item(key = "pref_cal_lead", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_cal_lead_title),
                subtitle = stringResource(R.string.settings_cal_lead_subtitle, settings.calendarLeadMinutes),
                icon = GlanceIcons.CalendarMonth,
                onClick = {
                    val next = when (settings.calendarLeadMinutes) {
                        15 -> 30
                        30 -> 45
                        45 -> 60
                        else -> 15
                    }
                    onSetCalendarLead(next)
                },
                badgeText = stringResource(R.string.settings_minutes_badge, settings.calendarLeadMinutes)
            )
        }

        item(key = "pref_bedtime", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = stringResource(R.string.settings_bedtime_title),
                subtitle = if (settings.localBedtimeEnabled) {
                    stringResource(R.string.settings_bedtime_on, settings.localBedtimeHour, settings.localBedtimeMinute)
                } else {
                    stringResource(R.string.settings_bedtime_off)
                },
                icon = GlanceIcons.Bedtime,
                useTertiaryBadge = true,
                onClick = { showBedtimePicker = true },
                trailing = {
                    ExpressiveSwitch(
                        checked = settings.localBedtimeEnabled,
                        onCheckedChange = { onSetLocalBedtime(it, settings.localBedtimeHour, settings.localBedtimeMinute) }
                    )
                }
            )
        }

        // Group 4: Dismiss Original Notifications (per listener-dependent feature)
        item(key = "sec_dismiss_orig", contentType = "section_label") { ExpressiveSectionLabel(stringResource(R.string.watched_dismiss_title)) }

        val dismissModules = FeatureModule.listenerDependentModules
        items(
            count = dismissModules.size,
            key = { "dismiss_orig_${dismissModules[it].key}" },
            contentType = { "dismiss_row" }
        ) { idx ->
            val module = dismissModules[idx]
            val dismissEnabled = settings.shouldDismissOriginal(module)
            ExpressiveGroupedRow(
                position = groupPositionFor(idx, dismissModules.size),
                title = stringResource(module.titleRes),
                subtitle = stringResource(module.dismissOriginalSubtitleRes ?: R.string.settings_dismiss_default),
                icon = moduleIcon(module),
                useTertiaryBadge = idx % 2 == 1,
                onClick = { onToggleDismissOriginal(module, !dismissEnabled) },
                trailing = {
                    ExpressiveSwitch(
                        checked = dismissEnabled,
                        onCheckedChange = { onToggleDismissOriginal(module, it) }
                    )
                }
            )
        }

        // Group 5: Optional API Key
        item(key = "sec_api_key", contentType = "section_label") { ExpressiveSectionLabel(stringResource(R.string.settings_section_api)) }

        item(key = "api_weather_key", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.SINGLE,
                title = stringResource(R.string.settings_api_title),
                subtitle = stringResource(if (settings.weatherApiKey.isBlank()) R.string.settings_api_unset else R.string.settings_api_set),
                icon = GlanceIcons.Key,
                onClick = {
                    apiKeyState.setTextAndPlaceCursorAtEnd(settings.weatherApiKey)
                    showApiKeyPlaintext = false
                    editingWeatherKey = true
                },
                trailing = { Icon(GlanceIcons.ChevronRight, contentDescription = null) }
            )
        }

        // Group 6: Self-Test Playground
        item(key = "sec_selftest", contentType = "section_label") { ExpressiveSectionLabel(stringResource(R.string.settings_section_selftest)) }

        item(key = "test_metric", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = stringResource(R.string.settings_test_metric_title),
                subtitle = stringResource(R.string.settings_test_metric_subtitle),
                icon = GlanceIcons.AutoAwesome,
                onClick = { onSendTest(TestUpdateStyle.METRIC) },
                trailing = { Icon(GlanceIcons.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_progress", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_test_progress_title),
                subtitle = stringResource(R.string.settings_test_progress_subtitle),
                icon = GlanceIcons.AutoAwesome,
                useTertiaryBadge = true,
                onClick = { onSendTest(TestUpdateStyle.PROGRESS) },
                trailing = { Icon(GlanceIcons.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_sports", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_test_sports_title),
                subtitle = stringResource(R.string.settings_test_sports_subtitle),
                icon = GlanceIcons.SportsSoccer,
                useTertiaryBadge = true,
                onClick = { onSendTest(TestUpdateStyle.SPORTS) },
                trailing = { Icon(GlanceIcons.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_chrono", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = stringResource(R.string.settings_test_chrono_title),
                subtitle = stringResource(R.string.settings_test_chrono_subtitle),
                icon = GlanceIcons.Timer,
                onClick = { onSendTest(TestUpdateStyle.CHRONO) },
                trailing = { Icon(GlanceIcons.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_sandbox", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = stringResource(R.string.settings_test_sandbox_title),
                subtitle = stringResource(R.string.settings_test_sandbox_subtitle),
                icon = GlanceIcons.BugReport,
                useTertiaryBadge = true,
                onClick = onOpenTestParser,
                trailing = { Icon(GlanceIcons.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun grantBadge(granted: Boolean): String =
    stringResource(if (granted) R.string.badge_ok else R.string.badge_grant)
