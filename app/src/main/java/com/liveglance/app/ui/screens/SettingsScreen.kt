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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.unit.dp
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.engine.ai.LlmDownloadState
import com.liveglance.app.engine.ai.formatBytes
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveScreenHeader
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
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
    onSendTest: (String) -> Unit,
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
            title = { Text("Optional WeatherAPI.com key") },
            text = {
                Column {
                    Text(
                        text = "Optional free key for official global CAP weather alerts. Leave blank to use keyless Open-Meteo thresholds.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedSecureTextField(
                        state = apiKeyState,
                        label = { Text("API Key") },
                        textObfuscationMode = if (showApiKeyPlaintext) {
                            TextObfuscationMode.Visible
                        } else {
                            TextObfuscationMode.RevealLastTyped
                        },
                        trailingIcon = {
                            IconButton(onClick = { showApiKeyPlaintext = !showApiKeyPlaintext }) {
                                Icon(
                                    imageVector = if (showApiKeyPlaintext) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (showApiKeyPlaintext) "Hide API key" else "Show API key"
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
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    editingWeatherKey = false
                    showApiKeyPlaintext = false
                }) { Text("Cancel") }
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
            title = { Text("Local bedtime schedule") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(onClick = {
                    onSetLocalBedtime(true, timePickerState.hour, timePickerState.minute)
                    showBedtimePicker = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showBedtimePicker = false }) { Text("Cancel") }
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
        item(key = "header", contentType = "header") { ExpressiveScreenHeader(title = "Settings") }

        // Group 1: Live Updates & Permissions
        item(key = "sec_security", contentType = "section_label") { ExpressiveSectionLabel("Live Updates & security") }

        item(key = "perm_promoted", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = "Promoted Live Updates",
                subtitle = if (readiness.promotedLiveUpdatesAllowed) {
                    "Allowed · Chips & lock screen cards active"
                } else {
                    "Tap to allow Live Updates in Android Settings"
                },
                icon = Icons.Rounded.AutoAwesome,
                selected = readiness.promotedLiveUpdatesAllowed,
                onClick = onOpenPromotedSettings,
                trailing = {
                    Icon(
                        imageVector = if (readiness.promotedLiveUpdatesAllowed) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.AutoMirrored.Rounded.OpenInNew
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
                title = "Notifications permission",
                subtitle = if (readiness.postNotificationsGranted) "Granted" else "Required to post Live Updates",
                icon = Icons.Rounded.NotificationsActive,
                useTertiaryBadge = true,
                onClick = onRequestPostNotifications,
                badgeText = if (readiness.postNotificationsGranted) "OK" else "Grant"
            )
        }

        item(key = "perm_aapm", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = "Android Advanced Protection",
                subtitle = if (readiness.advancedProtectionEnabled) {
                    "Enabled on device · 100% compatible (no Accessibility / cleartext)"
                } else {
                    "Compatible · Zero Accessibility, overlay, or Dev Options used"
                },
                icon = Icons.Rounded.Shield,
                badgeText = "Safe"
            )
        }

        // Group 2: Feature Permissions
        item(key = "sec_module_perms", contentType = "section_label") { ExpressiveSectionLabel("Module permissions") }

        item(key = "perm_listener", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = "Notification access (opt-in)",
                subtitle = if (readiness.notificationListenerEnabled) {
                    "Enabled · Capturing food/package/bedtime alerts"
                } else {
                    "Optional · Needed only for #11 Food, #12 Packages & mirroring"
                },
                icon = Icons.Rounded.Notifications,
                onClick = onOpenListenerSettings,
                trailing = {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                }
            )
        }

        item(key = "perm_calendar", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Calendar access",
                subtitle = if (readiness.calendarGranted) "Granted · #9 Upcoming & #16 Travel" else "Tap to grant for Upcoming & Flights",
                icon = Icons.Rounded.CalendarMonth,
                useTertiaryBadge = true,
                onClick = onRequestCalendar,
                badgeText = if (readiness.calendarGranted) "OK" else "Grant"
            )
        }

        item(key = "perm_location", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Coarse location",
                subtitle = if (readiness.coarseLocationGranted) "Granted · #1 Weather, #6 AQI, #7 Alerts" else "Tap to grant for local weather & AQI",
                icon = Icons.Rounded.LocationOn,
                onClick = onRequestLocation,
                badgeText = if (readiness.coarseLocationGranted) "OK" else "Grant"
            )
        }

        item(key = "perm_bluetooth", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Bluetooth devices",
                subtitle = if (readiness.bluetoothConnectGranted) "Granted · #21 Connected devices" else "Tap to grant for headphone battery",
                icon = Icons.Rounded.Bluetooth,
                useTertiaryBadge = true,
                onClick = onRequestBluetooth,
                badgeText = if (readiness.bluetoothConnectGranted) "OK" else "Grant"
            )
        }

        item(key = "perm_exact_alarm", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = "Exact alarms",
                subtitle = if (readiness.exactAlarmsAllowed) "Allowed · Timely event & bedtime triggers" else "Tap to allow exact countdown timing",
                icon = Icons.Rounded.Alarm,
                onClick = onOpenExactAlarmSettings,
                trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) }
            )
        }

        // Group 2b: On-device AI parser (LiteRT-LM)
        item(key = "sec_ai", contentType = "section_label") { ExpressiveSectionLabel("On-device AI parser") }

        item(key = "ai_model_row", contentType = "row") {
            val aiSubtitle = when (val dl = llmDownloadState) {
                is LlmDownloadState.Downloading -> {
                    val pct = (dl.progressFraction * 100).toInt()
                    "Downloading ${dl.modelName} · $pct% (${formatBytes(dl.bytesDownloaded)} / ${formatBytes(dl.totalBytes)})"
                }
                is LlmDownloadState.Importing -> "Importing ${dl.fileName}…"
                is LlmDownloadState.Error -> dl.message
                LlmDownloadState.Idle -> if (activeLlmModelName != null) {
                    "$activeLlmModelName active · Offline Food, Package & Airline AI"
                } else {
                    "Not installed · Download free offline Gemma 4 or Qwen3"
                }
            }
            val aiBadge = when (llmDownloadState) {
                is LlmDownloadState.Downloading -> "${(llmDownloadState.progressFraction * 100).toInt()}%"
                is LlmDownloadState.Importing -> "…"
                else -> if (activeLlmModelName != null) "Ready" else "Setup"
            }
            ExpressiveGroupedRow(
                position = GroupPosition.SINGLE,
                title = "On-device AI model (Gemma / Qwen)",
                subtitle = aiSubtitle,
                icon = Icons.Rounded.AutoAwesome,
                selected = activeLlmModelName != null,
                onClick = onOpenLocalAiModel,
                badgeText = aiBadge
            )
        }

        // Group 3: Preferences
        item(key = "sec_prefs", contentType = "section_label") { ExpressiveSectionLabel("Preferences") }

        item(key = "pref_temp", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = "Temperature in Fahrenheit (°F)",
                subtitle = if (settings.useFahrenheit) "Showing °F" else "Showing °C (Celsius)",
                icon = Icons.Rounded.Thermostat,
                useTertiaryBadge = true,
                trailing = {
                    ExpressiveSwitch(checked = settings.useFahrenheit, onCheckedChange = onToggleFahrenheit)
                }
            )
        }

        item(key = "pref_aqi", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "AQI alert threshold",
                subtitle = "Alert when US AQI ≥ ${settings.aqiThreshold} (tap to cycle 100 / 125 / 150)",
                icon = Icons.Rounded.Air,
                onClick = {
                    val next = when (settings.aqiThreshold) {
                        100 -> 125
                        125 -> 150
                        else -> 100
                    }
                    onSetAqiThreshold(next)
                },
                badgeText = "${settings.aqiThreshold}"
            )
        }

        item(key = "pref_finance", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Finance move alert",
                subtitle = "Alert when a watched ticker moves ±${settings.financeMoveThresholdPercent}% (tap to cycle)",
                icon = Icons.Rounded.Timer,
                useTertiaryBadge = true,
                onClick = {
                    val next = when (settings.financeMoveThresholdPercent) {
                        2.0 -> 3.0
                        3.0 -> 5.0
                        else -> 2.0
                    }
                    onSetFinanceThreshold(next)
                },
                badgeText = "±${settings.financeMoveThresholdPercent}%"
            )
        }

        item(key = "pref_cal_lead", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Calendar lead time",
                subtitle = "Default ${settings.calendarLeadMinutes}m before events + each event's own reminders (tap to cycle)",
                icon = Icons.Rounded.CalendarMonth,
                onClick = {
                    val next = when (settings.calendarLeadMinutes) {
                        15 -> 30
                        30 -> 45
                        45 -> 60
                        else -> 15
                    }
                    onSetCalendarLead(next)
                },
                badgeText = "${settings.calendarLeadMinutes}m"
            )
        }

        item(key = "pref_bedtime", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = "Local bedtime schedule",
                subtitle = if (settings.localBedtimeEnabled) {
                    String.format(java.util.Locale.US, "Scheduled %02d:%02d · Tap to change time", settings.localBedtimeHour, settings.localBedtimeMinute)
                } else {
                    "Off · Tap to pick a bedtime or toggle on"
                },
                icon = Icons.Rounded.Bedtime,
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
        item(key = "sec_dismiss_orig", contentType = "section_label") { ExpressiveSectionLabel("Dismiss original notifications") }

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
                title = module.title,
                subtitle = module.dismissOriginalSubtitle ?: "Dismiss source notification after promotion",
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
        item(key = "sec_api_key", contentType = "section_label") { ExpressiveSectionLabel("Optional API key") }

        item(key = "api_weather_key", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.SINGLE,
                title = "WeatherAPI.com key",
                subtitle = if (settings.weatherApiKey.isBlank()) "Not set · Using keyless Open-Meteo" else "Configured (encrypted) for official CAP alerts",
                icon = Icons.Rounded.Key,
                onClick = {
                    apiKeyState.setTextAndPlaceCursorAtEnd(settings.weatherApiKey)
                    showApiKeyPlaintext = false
                    editingWeatherKey = true
                },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
            )
        }

        // Group 6: Self-Test Playground
        item(key = "sec_selftest", contentType = "section_label") { ExpressiveSectionLabel("Self-test playground") }

        item(key = "test_metric", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.TOP,
                title = "Test MetricStyle Live Update",
                subtitle = "Posts Android 17/18 3-metric Live Update card + chip",
                icon = Icons.Rounded.AutoAwesome,
                onClick = { onSendTest("METRIC") },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_progress", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Test ProgressStyle Live Update",
                subtitle = "Posts 4-stage delivery progress bar + 12m ETA chip",
                icon = Icons.Rounded.AutoAwesome,
                useTertiaryBadge = true,
                onClick = { onSendTest("PROGRESS") },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_sports", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Test Sports match Live Update",
                subtitle = "Posts live score card with dual ESPN team crest badge",
                icon = Icons.Rounded.SportsSoccer,
                useTertiaryBadge = true,
                onClick = { onSendTest("SPORTS") },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_chrono", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.MIDDLE,
                title = "Test Chronometer Countdown",
                subtitle = "Posts live ticking 5-minute countdown chip",
                icon = Icons.Rounded.Timer,
                onClick = { onSendTest("CHRONO") },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "test_sandbox", contentType = "row") {
            ExpressiveGroupedRow(
                position = GroupPosition.BOTTOM,
                title = "On-device AI parser sandbox",
                subtitle = "Test English & Arabic notifications live on Gemma 4 / Qwen3",
                icon = Icons.Rounded.BugReport,
                useTertiaryBadge = true,
                onClick = onOpenTestParser,
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
            )
        }

        item(key = "bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(16.dp)) }
    }
}
