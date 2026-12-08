package com.liveglance.app.ui.screens

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.ModuleCategory
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.ui.components.ExpressiveFilterChip
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveScreenHeader
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.model.ActivityLogUi
import com.liveglance.app.ui.theme.glanceCardBackground
import com.liveglance.app.ui.theme.glancePageBackground
import java.util.Date

/** Activity log filter chips; persisted by enum name so it survives config change & process death. */
enum class ActivityFilter(@param:StringRes val labelRes: Int, private val category: ModuleCategory? = null) {
    ALL(R.string.activity_filter_all),
    ACTIVE(R.string.activity_filter_active),
    ENVIRONMENT(ModuleCategory.ENVIRONMENT.labelRes, ModuleCategory.ENVIRONMENT),
    LIVE_TRACKING(ModuleCategory.LIVE_TRACKING.labelRes, ModuleCategory.LIVE_TRACKING),
    SCHEDULE_ORDERS(ModuleCategory.SCHEDULE_ORDERS.labelRes, ModuleCategory.SCHEDULE_ORDERS),
    DEVICE(ModuleCategory.DEVICE.labelRes, ModuleCategory.DEVICE);

    fun matches(entry: ActivityLogUi): Boolean = when (this) {
        ALL -> true
        ACTIVE -> entry.active
        else -> entry.module?.category == category
    }

    fun apply(logs: List<ActivityLogUi>): List<ActivityLogUi> =
        if (this == ALL) logs else logs.filter(::matches)
}

@Composable
fun ActivityScreen(
    logs: List<ActivityLogUi>,
    readiness: SystemReadiness,
    onOpenTestParser: () -> Unit,
    onSendQuickTest: () -> Unit,
    onClearLogs: () -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    var selectedFilter by rememberSaveable { mutableStateOf(ActivityFilter.ALL) }

    val filtered = remember(logs, selectedFilter) { selectedFilter.apply(logs) }

    val activeCount = remember(logs) { logs.count { it.active } }
    val timeFormatter = remember(context) { DateFormat.getTimeFormat(context) }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
    val cardBackground = glanceCardBackground()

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
        item(key = "header", contentType = "header") {
            ExpressiveScreenHeader(title = stringResource(R.string.tab_activity))
        }

        // Material 3 Expressive Activity Summary Hero Card
        item(key = "summary_card", contentType = "summary") {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = cardBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.activity_log_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = pluralStringResource(R.plurals.activity_posted_count, logs.size, logs.size),
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (readiness.advancedProtectionEnabled) {
                            pluralStringResource(R.plurals.activity_active_now_ap, activeCount, activeCount)
                        } else {
                            pluralStringResource(R.plurals.activity_active_now, activeCount, activeCount)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.height(34.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        if (readiness.promotedLiveUpdatesAllowed) R.string.activity_promoted_on else R.string.activity_promoted_off
                                    ),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        if (logs.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClick = onClearLogs)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = GlanceIcons.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.action_clear),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Expressive tertiaryFixed "+ Test parser" pill + borderless filter chips row
        item(key = "filter_row", contentType = "filter_row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryFixed,
                    contentColor = MaterialTheme.colorScheme.onTertiaryFixed,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onOpenTestParser)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.activity_test_parser),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1
                        )
                    }
                }

                ActivityFilter.entries.forEach { filter ->
                    ExpressiveFilterChip(
                        label = stringResource(filter.labelRes),
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter }
                    )
                }
            }
        }

        item(key = "section_recent", contentType = "section_label") {
            ExpressiveSectionLabel(stringResource(R.string.activity_recent))
        }

        if (filtered.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = stringResource(R.string.activity_empty_title),
                    subtitle = stringResource(R.string.activity_empty_subtitle),
                    icon = GlanceIcons.NotificationsActive,
                    useTertiaryBadge = true,
                    onClick = onSendQuickTest
                )
            }
        } else {
            items(
                count = filtered.size,
                key = { "log_${filtered[it].id}" },
                contentType = { "log_row" }
            ) { idx ->
                val item = filtered[idx]
                val mod = item.module
                val timeStr = timeFormatter.format(Date(item.timestampMs))
                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, filtered.size),
                    title = item.title,
                    subtitle = stringResource(R.string.activity_row_subtitle, item.sourceApp, item.templateType, timeStr, item.body),
                    icon = mod?.let { moduleIcon(it) } ?: GlanceIcons.NotificationsActive,
                    useTertiaryBadge = idx % 2 == 1,
                    badgeText = if (item.active) stringResource(R.string.badge_live) else item.chipText.takeIf { it.isNotBlank() }
                )
            }
        }
    }
}
