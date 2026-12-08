package com.liveglance.app.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.liveglance.app.core.data.ActivityLogEntity
import com.liveglance.app.core.data.AppSettings
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.ModuleCategory
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveScreenHeader
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.LiveGlanceHeroCard
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.theme.glancePageBackground

private val MODULES_BY_CATEGORY: Map<ModuleCategory, List<FeatureModule>> =
    ModuleCategory.entries.associateWith { cat ->
        FeatureModule.entries.filter { it.category == cat }
    }

fun moduleIcon(module: FeatureModule): ImageVector = when (module) {
    FeatureModule.WEATHER -> Icons.Rounded.WbCloudy
    FeatureModule.AIR_QUALITY -> Icons.Rounded.Air
    FeatureModule.SEVERE_ALERTS -> Icons.Rounded.WarningAmber
    FeatureModule.SPORTS -> Icons.Rounded.SportsSoccer
    FeatureModule.FINANCE -> Icons.AutoMirrored.Rounded.TrendingUp
    FeatureModule.TRAVEL -> Icons.Rounded.Flight
    FeatureModule.UPCOMING -> Icons.Rounded.CalendarMonth
    FeatureModule.FOOD_ORDERS -> Icons.Rounded.ShoppingBag
    FeatureModule.PACKAGE_DELIVERY -> Icons.Rounded.LocalShipping
    FeatureModule.BEDTIME -> Icons.Rounded.Bedtime
    FeatureModule.CONNECTED_DEVICES -> Icons.Rounded.Headphones
    FeatureModule.FLASHLIGHT -> Icons.Rounded.FlashlightOn
}

@Composable
fun HomeScreen(
    settings: AppSettings,
    readiness: SystemReadiness,
    activeLogs: List<ActivityLogEntity>,
    sportsCount: Int,
    tickerCount: Int,
    foodAppsCount: Int,
    packageAppsCount: Int,
    flightsCount: Int,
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
            ExpressiveScreenHeader(title = "Glance")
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
                ExpressiveSectionLabel("Active Live Updates")
            }
            items(
                count = activeLogs.size,
                key = { "active_${activeLogs[it].id}" },
                contentType = { "active_row" }
            ) { idx ->
                val item = activeLogs[idx]
                val mod = FeatureModule.fromKey(item.moduleKey)
                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, activeLogs.size),
                    title = item.title,
                    subtitle = item.body,
                    icon = mod?.let { moduleIcon(it) } ?: Icons.Rounded.NotificationsActive,
                    useTertiaryBadge = idx % 2 == 1,
                    badgeText = item.chipText.takeIf { it.isNotBlank() },
                    trailing = {
                        IconButton(onClick = { onDismissActive(item.notificationId) }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss",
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
                ExpressiveSectionLabel(category.label)
            }
            items(
                count = modules.size,
                key = { "mod_${modules[it].key}" },
                contentType = { "module_row" }
            ) { idx ->
                val module = modules[idx]
                val enabled = settings.isEnabled(module)
                val dynamicSub = when (module) {
                    FeatureModule.SPORTS -> if (sportsCount == 0) "No teams added · Tap to add" else "$sportsCount team(s) tracked"
                    FeatureModule.FINANCE -> if (tickerCount == 0) "No tickers added · Tap to add" else "$tickerCount ticker(s) watched"
                    FeatureModule.FOOD_ORDERS -> if (foodAppsCount == 0) "No apps watched · Tap to pick" else "$foodAppsCount delivery app(s)"
                    FeatureModule.PACKAGE_DELIVERY -> if (packageAppsCount == 0) "No apps watched · Tap to pick" else "$packageAppsCount courier/shop app(s)"
                    FeatureModule.TRAVEL -> if (flightsCount == 0) "Calendar flights + manual · Tap to add" else "$flightsCount flight(s) tracked"
                    else -> module.subtitle
                }

                ExpressiveGroupedRow(
                    position = groupPositionFor(idx, modules.size),
                    title = module.title,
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
