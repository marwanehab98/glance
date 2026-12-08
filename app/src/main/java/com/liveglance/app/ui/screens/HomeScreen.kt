package com.liveglance.app.ui.screens

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.ModuleCategory
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveScreenHeader
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.LiveGlanceHeroCard
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.model.ActivityLogUi
import com.liveglance.app.ui.model.HomeModuleCounts
import com.liveglance.app.ui.theme.glancePageBackground

private val MODULES_BY_CATEGORY: Map<ModuleCategory, List<FeatureModule>> =
    ModuleCategory.entries.associateWith { cat ->
        FeatureModule.entries.filter { it.category == cat }
    }

fun moduleIcon(module: FeatureModule): ImageVector = when (module) {
    FeatureModule.WEATHER -> GlanceIcons.WbCloudy
    FeatureModule.AIR_QUALITY -> GlanceIcons.Air
    FeatureModule.SEVERE_ALERTS -> GlanceIcons.WarningAmber
    FeatureModule.SPORTS -> GlanceIcons.SportsSoccer
    FeatureModule.FINANCE -> GlanceIcons.TrendingUp
    FeatureModule.TRAVEL -> GlanceIcons.Flight
    FeatureModule.UPCOMING -> GlanceIcons.CalendarMonth
    FeatureModule.FOOD_ORDERS -> GlanceIcons.ShoppingBag
    FeatureModule.PACKAGE_DELIVERY -> GlanceIcons.LocalShipping
    FeatureModule.BEDTIME -> GlanceIcons.Bedtime
    FeatureModule.CONNECTED_DEVICES -> GlanceIcons.Headphones
    FeatureModule.FLASHLIGHT -> GlanceIcons.FlashlightOn
}

@Composable
fun HomeScreen(
    settings: AppSettings,
    readiness: SystemReadiness,
    activeLogs: List<ActivityLogUi>,
    counts: HomeModuleCounts,
    onHeroPillClick: () -> Unit,
    onToggleModule: (FeatureModule, Boolean) -> Unit,
    onOpenModuleConfig: (FeatureModule) -> Unit,
    onDismissActive: (Int) -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val layoutDirection = LocalLayoutDirection.current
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
        item(key = "header", contentType = "header") {
            ExpressiveScreenHeader(title = stringResource(R.string.app_name))
        }

        item(key = "hero", contentType = "hero") {
            LiveGlanceHeroCard(
                readiness = readiness,
                enabledModuleCount = settings.enabledModules.size,
                activeLiveCount = activeLogs.size,
                onPillClick = onHeroPillClick
            )
        }

        if (activeLogs.isNotEmpty()) {
            item(key = "active_label", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.home_active_header))
            }
            items(
                count = activeLogs.size,
                key = { "active_${activeLogs[it].id}" },
                contentType = { "active_row" }
            ) { idx ->
                val item = activeLogs[idx]
                val mod = item.module
                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, activeLogs.size),
                    title = item.title,
                    subtitle = item.body,
                    icon = mod?.let { moduleIcon(it) } ?: GlanceIcons.NotificationsActive,
                    useTertiaryBadge = idx % 2 == 1,
                    badgeText = item.chipText.takeIf { it.isNotBlank() },
                    trailing = {
                        IconButton(onClick = { onDismissActive(item.notificationId) }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_dismiss),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }
        }

        ModuleCategory.entries.forEach { category ->
            val modules = MODULES_BY_CATEGORY[category].orEmpty()
            item(key = "cat_${category.name}", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(category.labelRes))
            }
            items(
                count = modules.size,
                key = { "mod_${modules[it].key}" },
                contentType = { "module_row" }
            ) { idx ->
                val module = modules[idx]
                val enabled = settings.isEnabled(module)
                val dynamicSub = when (module) {
                    FeatureModule.SPORTS -> countSubtitle(counts.sports, R.string.home_sports_empty, R.plurals.home_sports_count)
                    FeatureModule.FINANCE -> countSubtitle(counts.tickers, R.string.home_finance_empty, R.plurals.home_finance_count)
                    FeatureModule.FOOD_ORDERS -> countSubtitle(counts.foodApps, R.string.home_apps_empty, R.plurals.home_food_count)
                    FeatureModule.PACKAGE_DELIVERY -> countSubtitle(counts.packageApps, R.string.home_apps_empty, R.plurals.home_package_count)
                    FeatureModule.TRAVEL -> countSubtitle(counts.flights, R.string.home_travel_empty, R.plurals.home_travel_count)
                    else -> stringResource(module.subtitleRes)
                }

                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, modules.size),
                    title = stringResource(module.titleRes),
                    subtitle = dynamicSub,
                    icon = moduleIcon(module),
                    useTertiaryBadge = idx % 2 == 1,
                    onClick = { onOpenModuleConfig(module) },
                    trailing = {
                        Row {
                            ExpressiveSwitch(
                                checked = enabled,
                                onCheckedChange = { onToggleModule(module, it) }
                            )
                        }
                    }
                )
            }
        }

        item(key = "bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun countSubtitle(count: Int, @StringRes emptyRes: Int, @PluralsRes countRes: Int): String =
    if (count == 0) stringResource(emptyRes) else pluralStringResource(countRes, count, count)
