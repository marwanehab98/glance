package com.liveglance.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSearchBar
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.model.InstalledAppInfo
import com.liveglance.app.ui.model.WatchedAppUi

fun watchedAppsTitleRes(category: WatchedAppCategory): Int = when (category) {
    WatchedAppCategory.FOOD -> R.string.watched_title_food
    WatchedAppCategory.PACKAGE -> R.string.watched_title_package
    WatchedAppCategory.AIRLINE -> R.string.watched_title_airline
}

@Composable
fun WatchedAppsScreen(
    category: WatchedAppCategory,
    installedApps: List<InstalledAppInfo>,
    watchedApps: List<WatchedAppUi>,
    activeLlmModelName: String?,
    onOpenLocalAiModel: () -> Unit,
    dismissOriginal: Boolean,
    onToggleDismissOriginal: (Boolean) -> Unit,
    onLoadInstalled: () -> Unit,
    onToggleApp: (packageName: String, label: String, currentlyWatched: Boolean) -> Unit,
    onBack: () -> Unit
) {
    var search by rememberSaveable { mutableStateOf("") }
    val currentLoadInstalled by rememberUpdatedState(onLoadInstalled)
    LaunchedEffect(Unit) { currentLoadInstalled() }

    val watchedPkgs = remember(watchedApps, category) {
        watchedApps.filter { it.category == category }.map { it.packageName }.toSet()
    }
    val filtered = remember(installedApps, search, watchedPkgs) {
        installedApps
            .filter { search.isBlank() || it.label.contains(search, true) || it.packageName.contains(search, true) }
            .sortedByDescending { it.packageName in watchedPkgs }
    }

    PredictiveBackDetailScaffold(title = stringResource(watchedAppsTitleRes(category)), onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "ai_banner", contentType = "row") {
                val ready = activeLlmModelName != null
                ExpressiveGroupedRow(
                    position = GroupPosition.TOP,
                    title = if (ready) {
                        stringResource(R.string.watched_ai_ready_title, activeLlmModelName.orEmpty())
                    } else {
                        stringResource(R.string.watched_ai_setup_title)
                    },
                    subtitle = stringResource(
                        if (ready) R.string.watched_ai_ready_subtitle else R.string.watched_ai_setup_subtitle
                    ),
                    icon = GlanceIcons.AutoAwesome,
                    selected = ready,
                    onClick = onOpenLocalAiModel,
                    badgeText = stringResource(if (ready) R.string.badge_ready else R.string.badge_setup)
                )
            }
            item(key = "dismiss_orig", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.BOTTOM,
                    title = stringResource(R.string.watched_dismiss_title),
                    subtitle = stringResource(R.string.watched_dismiss_subtitle),
                    icon = GlanceIcons.DeleteOutline,
                    useTertiaryBadge = dismissOriginal,
                    onClick = { onToggleDismissOriginal(!dismissOriginal) },
                    trailing = {
                        ExpressiveSwitch(
                            checked = dismissOriginal,
                            onCheckedChange = onToggleDismissOriginal
                        )
                    }
                )
            }
            item(key = "spacer", contentType = "spacer") { Spacer(Modifier.height(10.dp)) }
            item(key = "search_bar", contentType = "search_bar") {
                ExpressiveSearchBar(
                    query = search,
                    onQueryChange = { search = it },
                    placeholder = stringResource(R.string.watched_filter_placeholder),
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            item(key = "sec_watched", contentType = "section_label") {
                ExpressiveSectionLabel(pluralStringResource(R.plurals.watched_apps_count, watchedPkgs.size, watchedPkgs.size))
            }
            items(
                count = filtered.size,
                key = { filtered[it].packageName },
                contentType = { "app_row" }
            ) { idx ->
                val app = filtered[idx]
                val checked = app.packageName in watchedPkgs
                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, filtered.size),
                    title = app.label,
                    subtitle = app.packageName,
                    icon = GlanceIcons.Apps,
                    useTertiaryBadge = checked,
                    onClick = { onToggleApp(app.packageName, app.label, checked) },
                    trailing = {
                        ExpressiveSwitch(
                            checked = checked,
                            onCheckedChange = { onToggleApp(app.packageName, app.label, checked) }
                        )
                    }
                )
            }
        }
    }
}
