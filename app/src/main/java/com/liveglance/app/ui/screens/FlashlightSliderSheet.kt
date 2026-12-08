package com.liveglance.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.R
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.engine.device.TorchState
import com.liveglance.app.ui.AppViewModelFactory
import com.liveglance.app.ui.FlashlightViewModel
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.theme.glanceCardBackground
import com.liveglance.app.ui.theme.glancePageBackground
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlashlightBrightnessModalSheet(
    onDismiss: () -> Unit,
    vm: FlashlightViewModel = viewModel(
        factory = AppViewModelFactory(LiveGlanceApp.container(LocalContext.current))
    )
) {
    val torchState by vm.torchState.collectAsStateWithLifecycle()

    LaunchedEffect(vm) {
        vm.onSheetOpened()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            SheetValue.Hidden,
            setOf(SheetValue.Hidden, SheetValue.Expanded)
        ),
        containerColor = glancePageBackground()
    ) {
        FlashlightBrightnessSheetContent(
            torchState = torchState,
            onTogglePower = vm::togglePower,
            onSetLevel = vm::setLevel
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FlashlightBrightnessSheetContent(
    torchState: TorchState,
    onTogglePower: () -> Unit,
    onSetLevel: (level: Int, immediate: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val cardBackground = glanceCardBackground()
    val maxLevel = torchState.maxLevel.coerceAtLeast(1)

    var isDragging by remember { mutableStateOf(false) }
    val sliderState = remember(maxLevel) {
        SliderState(
            torchState.currentLevel.coerceIn(1, maxLevel).toFloat(),
            0,
            1f..maxLevel.toFloat()
        )
    }
    var lastAppliedLevel by remember(maxLevel) {
        mutableIntStateOf(torchState.currentLevel.coerceIn(1, maxLevel))
    }

    LaunchedEffect(torchState.currentLevel, isDragging) {
        if (!isDragging) {
            val clamped = torchState.currentLevel.coerceIn(1, maxLevel)
            sliderState.value = clamped.toFloat()
            lastAppliedLevel = clamped
        }
    }

    val activeLevel = sliderState.value.roundToInt().coerceIn(1, maxLevel)
    val displayPercent = if (torchState.isOn || isDragging) {
        TorchState.levelToPercent(activeLevel, maxLevel)
    } else {
        0
    }

    val badgeContainer by animateColorAsState(
        targetValue = if (torchState.isOn) {
            MaterialTheme.colorScheme.tertiaryFixed
        } else {
            MaterialTheme.colorScheme.primaryFixed
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "torchBadgeBg"
    )
    val badgeTint by animateColorAsState(
        targetValue = if (torchState.isOn) {
            MaterialTheme.colorScheme.onTertiaryFixed
        } else {
            MaterialTheme.colorScheme.onPrimaryFixed
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "torchBadgeTint"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header card with live brightness readout & hardware step badge
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cardBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(badgeContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (torchState.isOn) GlanceIcons.FlashlightOn else GlanceIcons.FlashlightOff,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(FeatureModule.FLASHLIGHT.titleRes),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when {
                            !torchState.supportsStrength -> stringResource(
                                if (torchState.isOn) R.string.flashlight_on_single else R.string.flashlight_off
                            )
                            torchState.isOn -> stringResource(R.string.flashlight_level, activeLevel, maxLevel)
                            else -> stringResource(R.string.flashlight_off_hint)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (torchState.isOn || isDragging) {
                        stringResource(R.string.flashlight_percent, displayPercent)
                    } else {
                        stringResource(R.string.flashlight_off)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (torchState.supportsStrength) {
            // Fine-grained continuous hardware brightness slider
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = cardBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = GlanceIcons.BrightnessLow,
                            contentDescription = stringResource(R.string.flashlight_min_brightness),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Slider(
                            state = sliderState,
                            onValueChange = { raw ->
                                isDragging = true
                                sliderState.value = raw
                                val nextLevel = raw.roundToInt().coerceIn(1, maxLevel)
                                if (nextLevel != lastAppliedLevel || !torchState.isOn) {
                                    lastAppliedLevel = nextLevel
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSetLevel(nextLevel, false)
                                }
                            },
                            onValueChangeFinished = {
                                val finalLevel = sliderState.value.roundToInt().coerceIn(1, maxLevel)
                                isDragging = false
                                lastAppliedLevel = finalLevel
                                onSetLevel(finalLevel, true)
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = GlanceIcons.BrightnessHigh,
                            contentDescription = stringResource(R.string.flashlight_max_brightness),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // 1-tap precision preset pills
                    val presets = remember(maxLevel) {
                        listOf(
                            FlashPreset(R.string.flashlight_preset_min, null, 1),
                            FlashPreset(R.string.flashlight_percent, 25, TorchState.percentToLevel(25, maxLevel)),
                            FlashPreset(R.string.flashlight_percent, 50, TorchState.percentToLevel(50, maxLevel)),
                            FlashPreset(R.string.flashlight_percent, 75, TorchState.percentToLevel(75, maxLevel)),
                            FlashPreset(R.string.flashlight_preset_max, null, maxLevel)
                        ).distinctBy { it.level }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (labelRes, percent, level) ->
                            val selected = torchState.isOn && activeLevel == level
                            Surface(
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryFixed
                                } else {
                                    glancePageBackground()
                                },
                                contentColor = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryFixed
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) {
                                        sliderState.value = level.toFloat()
                                        lastAppliedLevel = level
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSetLevel(level, true)
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (percent != null) stringResource(labelRes, percent) else stringResource(labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Expressive full-width toggle pill button
        Button(
            onClick = onTogglePower,
            shape = CircleShape,
            colors = if (torchState.isOn) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryFixed,
                    contentColor = MaterialTheme.colorScheme.onPrimaryFixed
                )
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(
                imageVector = if (torchState.isOn) GlanceIcons.FlashlightOff else GlanceIcons.FlashlightOn,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(if (torchState.isOn) R.string.flashlight_turn_off else R.string.flashlight_turn_on),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private data class FlashPreset(@param:StringRes val labelRes: Int, val percent: Int?, val level: Int)
