package com.liveglance.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.SystemReadiness
import com.liveglance.app.ui.theme.glanceCardBackground
import com.liveglance.app.ui.theme.glancePageBackground

enum class GroupPosition { SINGLE, TOP, MIDDLE, BOTTOM }

private val SingleGroupShape = RoundedCornerShape(24.dp)
private val TopGroupShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
private val MiddleGroupShape = RoundedCornerShape(6.dp)
private val BottomGroupShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 24.dp, bottomEnd = 24.dp)

fun groupShape(position: GroupPosition): RoundedCornerShape = when (position) {
    GroupPosition.SINGLE -> SingleGroupShape
    GroupPosition.TOP -> TopGroupShape
    GroupPosition.MIDDLE -> MiddleGroupShape
    GroupPosition.BOTTOM -> BottomGroupShape
}

fun groupPositionFor(index: Int, count: Int): GroupPosition = when {
    count <= 1 -> GroupPosition.SINGLE
    index == 0 -> GroupPosition.TOP
    index == count - 1 -> GroupPosition.BOTTOM
    else -> GroupPosition.MIDDLE
}

@Composable
fun ExpressiveScreenHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 22.dp)
    )
}

@Composable
fun ExpressiveSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 12.dp, top = 16.dp, bottom = 6.dp)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveGroupedRow(
    position: GroupPosition,
    title: String,
    subtitle: String,
    icon: ImageVector,
    useTertiaryBadge: Boolean = false,
    selected: Boolean = false,
    badgeText: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val shape = groupShape(position)
    val cardBackground = glanceCardBackground()
    val containerColorState = animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            cardBackground
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "rowColor"
    )
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    // Use Material 3 Fixed tonal roles so icon badges stay crisp & pastel in both light and dark modes
    val iconBg = when {
        useTertiaryBadge -> MaterialTheme.colorScheme.tertiaryFixed
        else -> MaterialTheme.colorScheme.primaryFixed
    }
    val iconTint = when {
        useTertiaryBadge -> MaterialTheme.colorScheme.onTertiaryFixed
        else -> MaterialTheme.colorScheme.onPrimaryFixed
    }

    Surface(
        shape = shape,
        color = Color.Transparent,
        contentColor = contentColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .drawBehind { drawRect(containerColorState.value) }
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        contentColor.copy(alpha = 0.78f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (badgeText != null) {
                Spacer(Modifier.width(10.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
        }
    }
}

@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        thumbContent = if (checked) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize)
                )
            }
        } else null
    )
}

@Composable
fun LiveGlanceHeroCard(
    readiness: SystemReadiness,
    enabledModuleCount: Int,
    activeLiveCount: Int,
    onPillClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val primaryFixed = MaterialTheme.colorScheme.primaryFixed
    val tertiaryFixed = MaterialTheme.colorScheme.tertiaryFixed
    val secondaryContainer = MaterialTheme.colorScheme.secondaryContainer
    val cardBackground = glanceCardBackground()

    val ready = readiness.postNotificationsGranted && readiness.promotedLiveUpdatesAllowed
    val pillText = when {
        !readiness.postNotificationsGranted -> stringResource(R.string.hero_grant_notifications)
        !readiness.promotedLiveUpdatesAllowed -> stringResource(R.string.hero_enable_live_updates)
        activeLiveCount > 0 -> pluralStringResource(R.plurals.hero_live_active, activeLiveCount, activeLiveCount, enabledModuleCount)
        else -> pluralStringResource(R.plurals.hero_ready, enabledModuleCount, enabledModuleCount, FeatureModule.entries.size)
    }
    val helperCaption = when {
        !ready -> stringResource(R.string.hero_caption_setup)
        readiness.advancedProtectionEnabled -> stringResource(R.string.hero_caption_aapm)
        else -> stringResource(R.string.hero_caption_ready)
    }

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
            // Dynamic-colored Material 3 Expressive illustration (cached brushes in drawWithCache)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.Center
            ) {
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val cardW = 192.dp.toPx()
                            val cardH = 104.dp.toPx()
                            val cardLeft = cx - cardW / 2f + 4.dp.toPx()
                            val cardTop = cy - cardH / 2f + 12.dp.toPx()

                            val pillBrush = Brush.horizontalGradient(
                                colors = listOf(primary, primaryFixed)
                            )
                            val cardBrush = Brush.linearGradient(
                                colors = listOf(primary, primaryContainer),
                                start = Offset(cardLeft, cardTop),
                                end = Offset(cardLeft + cardW, cardTop + cardH)
                            )
                            onDrawBehind {
                                // Ambient dual-circle dynamic backdrop
                                drawCircle(
                                    color = primaryContainer.copy(alpha = 0.45f),
                                    radius = size.minDimension * 0.46f,
                                    center = Offset(cx - 26.dp.toPx(), cy + 6.dp.toPx())
                                )
                                drawCircle(
                                    color = secondaryContainer.copy(alpha = 0.50f),
                                    radius = size.minDimension * 0.30f,
                                    center = Offset(cx + 58.dp.toPx(), cy - 22.dp.toPx())
                                )

                                // Tilted tertiaryFixed accent card behind
                                rotate(degrees = -9f, pivot = Offset(cx, cy + 12.dp.toPx())) {
                                    drawRoundRect(
                                        color = tertiaryFixed.copy(alpha = 0.88f),
                                        topLeft = Offset(cx - 94.dp.toPx(), cy - 42.dp.toPx()),
                                        size = Size(184.dp.toPx(), 102.dp.toPx()),
                                        cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx())
                                    )
                                }

                                // Top floating status-bar Live Update pill using pure dynamic primary/primaryFixed tones
                                drawRoundRect(
                                    brush = pillBrush,
                                    topLeft = Offset(cx - 48.dp.toPx(), cy - 68.dp.toPx()),
                                    size = Size(96.dp.toPx(), 24.dp.toPx()),
                                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                                )
                                drawCircle(
                                    color = onPrimary,
                                    radius = 4.dp.toPx(),
                                    center = Offset(cx - 33.dp.toPx(), cy - 56.dp.toPx())
                                )
                                drawRoundRect(
                                    color = onPrimary.copy(alpha = 0.88f),
                                    topLeft = Offset(cx - 21.dp.toPx(), cy - 59.dp.toPx()),
                                    size = Size(54.dp.toPx(), 6.dp.toPx()),
                                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                                )

                                // Tilted foreground Live Update card with primary -> primaryContainer gradient
                                rotate(degrees = 3f, pivot = Offset(cx, cy + 8.dp.toPx())) {
                                    drawRoundRect(
                                        brush = cardBrush,
                                        topLeft = Offset(cardLeft, cardTop),
                                        size = Size(cardW, cardH),
                                        cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx())
                                    )

                                    // Rounded live badge chip on top-left
                                    drawRoundRect(
                                        color = primaryFixed.copy(alpha = 0.92f),
                                        topLeft = Offset(cardLeft + 20.dp.toPx(), topOffset(cardTop, 22.dp.toPx())),
                                        size = Size(28.dp.toPx(), 22.dp.toPx()),
                                        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                                    )

                                    // Metric & progress bars inside card
                                    drawRoundRect(
                                        color = onPrimary.copy(alpha = 0.92f),
                                        topLeft = Offset(cardLeft + 58.dp.toPx(), cardTop + 24.dp.toPx()),
                                        size = Size(106.dp.toPx(), 9.dp.toPx()),
                                        cornerRadius = CornerRadius(4.5.dp.toPx(), 4.5.dp.toPx())
                                    )
                                    drawRoundRect(
                                        color = onPrimary.copy(alpha = 0.36f),
                                        topLeft = Offset(cardLeft + 58.dp.toPx(), cardTop + 42.dp.toPx()),
                                        size = Size(110.dp.toPx(), 7.dp.toPx()),
                                        cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                                    )
                                    drawRoundRect(
                                        color = tertiaryFixed.copy(alpha = 0.95f),
                                        topLeft = Offset(cardLeft + 58.dp.toPx(), cardTop + 42.dp.toPx()),
                                        size = Size(72.dp.toPx(), 7.dp.toPx()),
                                        cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                                    )

                                    // Four bottom indicator dots
                                    val dotY = cardTop + cardH - 22.dp.toPx()
                                    for (i in 0 until 4) {
                                        drawCircle(
                                            color = onPrimary.copy(alpha = 0.72f),
                                            radius = 3.2.dp.toPx(),
                                            center = Offset(cardLeft + 24.dp.toPx() + i * 11.dp.toPx(), dotY)
                                        )
                                    }
                                }
                            }
                        }
                )
            }

            Spacer(Modifier.height(8.dp))

            // Tonal status pill
            Surface(
                shape = RoundedCornerShape(50),
                color = if (ready) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.tertiaryFixed
                },
                contentColor = if (ready) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onTertiaryFixed
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClick = onPillClick)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = GlanceIcons.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = pillText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = helperCaption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun topOffset(base: Float, delta: Float): Float = base + delta

enum class MainTab(
    val route: String,
    @param:StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("home", R.string.tab_home, Icons.Rounded.Home, Icons.Outlined.Home),
    ACTIVITY("activity", R.string.tab_activity, GlanceIcons.ReceiptLong, GlanceIcons.ReceiptLongOutlined),
    SETTINGS("settings", R.string.tab_settings, Icons.Rounded.Settings, Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloatingExpressiveNavDock(
    currentTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    onQuickActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Floating pill nav bar using Material 3 Expressive Fixed tonal roles & motion
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryFixed,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MainTab.entries.forEach { tab ->
                    val isSelected = tab == currentTab
                    val pillBgState = animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryFixed
                        } else {
                            Color.Transparent
                        },
                        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                        label = "tabBg"
                    )
                    val contentTint by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.primaryFixed
                        } else {
                            MaterialTheme.colorScheme.onPrimaryFixed
                        },
                        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                        label = "tabFg"
                    )
                    val horizontalPad by animateDpAsState(
                        targetValue = if (isSelected) 16.dp else 14.dp,
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "tabPad"
                    )

                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(CircleShape)
                            .drawBehind { drawRect(pillBgState.value) }
                            .semantics { selected = isSelected }
                            .clickable(role = Role.Tab) { onSelectTab(tab) }
                            .padding(horizontal = horizontalPad),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = stringResource(tab.labelRes),
                            tint = contentTint,
                            modifier = Modifier.size(20.dp)
                        )
                        AnimatedVisibility(
                            visible = isSelected,
                            enter = expandHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) +
                                fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                            exit = shrinkHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) +
                                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
                        ) {
                            Row {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(tab.labelRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = contentTint
                                )
                            }
                        }
                    }
                }
            }
        }

        // Detached rounded-square companion FAB (primaryFixedDim / onPrimaryFixed)
        Surface(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(20.dp))
                .clickable(role = Role.Button, onClick = onQuickActionClick),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryFixedDim,
            contentColor = MaterialTheme.colorScheme.onPrimaryFixed,
            shadowElevation = 6.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = GlanceIcons.AutoAwesome,
                    contentDescription = stringResource(R.string.quick_actions_title),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

/**
 * Matching top fadeout gradient scrim behind the status bar so scrolling content
 * glides edge-to-edge behind system icons and dissolves seamlessly into the page surface.
 */
@Composable
fun EdgeToEdgeTopScrim(
    modifier: Modifier = Modifier,
    extraHeight: Dp = 32.dp
) {
    val surface = glancePageBackground()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(statusTop + extraHeight)
            .drawWithCache {
                val brush = Brush.verticalGradient(
                    0.0f to surface,
                    0.50f to surface.copy(alpha = 0.90f),
                    0.80f to surface.copy(alpha = 0.42f),
                    1.0f to Color.Transparent
                )
                onDrawBehind { drawRect(brush) }
            }
    )
}

/**
 * Matching bottom fadeout gradient scrim behind the floating nav dock & gesture bar
 * so scrolling content dissolves smoothly into the page surface.
 */
@Composable
fun EdgeToEdgeBottomScrim(
    modifier: Modifier = Modifier,
    extraHeight: Dp = 116.dp
) {
    val surface = glancePageBackground()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(navBottom + extraHeight)
            .drawWithCache {
                val brush = Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.28f to surface.copy(alpha = 0.46f),
                    0.66f to surface.copy(alpha = 0.90f),
                    1.0f to surface
                )
                onDrawBehind { drawRect(brush) }
            }
    )
}

/**
 * Borderless Material 3 Expressive pill search bar matching Pixel Settings & Glance card surfaces.
 * Always renders a clean single-line placeholder, inline clear button, optional loading indicator,
 * and integrated circular submit button.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    onSubmit: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    var isFocused by remember { mutableStateOf(false) }
    val textFieldState = rememberTextFieldState(initialText = query)
    val currentQuery by rememberUpdatedState(query)
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)

    LaunchedEffect(query) {
        if (textFieldState.text.toString() != query) {
            textFieldState.setTextAndPlaceCursorAtEnd(query)
        }
    }

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.collect { latest ->
            if (latest != currentQuery) {
                currentOnQueryChange(latest)
            }
        }
    }

    val searchIconTint by animateColorAsState(
        targetValue = if (isFocused || query.isNotEmpty()) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "searchIconTint"
    )

    Surface(
        shape = CircleShape,
        color = glanceCardBackground(),
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 18.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = searchIconTint,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    state = textFieldState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (onSubmit != null) ImeAction.Search else ImeAction.Done
                    ),
                    onKeyboardAction = {
                        keyboardController?.hide()
                        if (onSubmit != null) onSubmit()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused },
                    decorator = { innerTextField ->
                        if (textFieldState.text.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                )
            }

            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
            ) {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            onQueryChange("")
                            onClear?.invoke()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_clear_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier.size(38.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else if (onSubmit != null) {
                AnimatedVisibility(
                    visible = query.isNotBlank(),
                    enter = expandHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) +
                        fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = shrinkHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) +
                        fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(2.dp))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    keyboardController?.hide()
                                    onSubmit()
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = stringResource(R.string.action_search),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Borderless full-pill Material 3 Expressive filter chip matching Glance's surface system.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            glanceCardBackground()
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "chipContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "chipContent"
    )

    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .clip(CircleShape)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = selected,
                enter = expandHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) +
                    fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = shrinkHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
