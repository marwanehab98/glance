package com.liveglance.app.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liveglance.app.engine.device.FlashlightController
import com.liveglance.app.engine.device.TorchState
import com.liveglance.app.ui.theme.glanceCardBackground
import com.liveglance.app.ui.theme.glancePageBackground
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlashlightBrightnessModalSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val torchState by FlashlightController.torchState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        FlashlightController.register(context)
        FlashlightController.refreshState(context)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = glancePageBackground()
    ) {
        FlashlightBrightnessSheetContent(
            torchState = torchState,
            onTogglePower = {
                if (torchState.isOn) {
                    FlashlightController.turnOff(context)
                } else {
                    FlashlightController.turnOn(context, torchState.currentLevel)
                }
            },
            onSetLevel = { level, immediate ->
                FlashlightController.setStrengthLevel(context, level, publishImmediately = immediate)
            }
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
    var sliderValue by remember(maxLevel) {
        mutableFloatStateOf(torchState.currentLevel.coerceIn(1, maxLevel).toFloat())
    }
    var lastAppliedLevel by remember(maxLevel) {
        mutableIntStateOf(torchState.currentLevel.coerceIn(1, maxLevel))
    }

    LaunchedEffect(torchState.currentLevel, isDragging) {
        if (!isDragging) {
            val clamped = torchState.currentLevel.coerceIn(1, maxLevel)
            sliderValue = clamped.toFloat()
            lastAppliedLevel = clamped
        }
    }

    val activeLevel = sliderValue.roundToInt().coerceIn(1, maxLevel)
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
                        imageVector = if (torchState.isOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Flashlight",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when {
                            !torchState.supportsStrength -> if (torchState.isOn) "On · Single brightness hardware" else "Off"
                            torchState.isOn -> "Level $activeLevel of $maxLevel"
                            else -> "Off · Slide or pick a preset to turn on"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (torchState.isOn || isDragging) "$displayPercent%" else "Off",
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
                            imageVector = Icons.Rounded.BrightnessLow,
                            contentDescription = "Min brightness",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Slider(
                            value = sliderValue,
                            onValueChange = { raw ->
                                isDragging = true
                                sliderValue = raw
                                val nextLevel = raw.roundToInt().coerceIn(1, maxLevel)
                                if (nextLevel != lastAppliedLevel || !torchState.isOn) {
                                    lastAppliedLevel = nextLevel
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSetLevel(nextLevel, false)
                                }
                            },
                            onValueChangeFinished = {
                                val finalLevel = sliderValue.roundToInt().coerceIn(1, maxLevel)
                                isDragging = false
                                lastAppliedLevel = finalLevel
                                onSetLevel(finalLevel, true)
                            },
                            valueRange = 1f..maxLevel.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.BrightnessHigh,
                            contentDescription = "Max brightness",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // 1-tap precision preset pills
                    val presets = remember(maxLevel) {
                        listOf(
                            "Min" to 1,
                            "25%" to TorchState.percentToLevel(25, maxLevel),
                            "50%" to TorchState.percentToLevel(50, maxLevel),
                            "75%" to TorchState.percentToLevel(75, maxLevel),
                            "Max" to maxLevel
                        ).distinctBy { it.second }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (label, level) ->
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
                                        sliderValue = level.toFloat()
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
                                        text = label,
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
                imageVector = if (torchState.isOn) Icons.Rounded.FlashlightOff else Icons.Rounded.FlashlightOn,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (torchState.isOn) "Turn off flashlight" else "Turn on flashlight",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
