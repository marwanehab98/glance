package com.liveglance.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.liveglance.app.ui.screens.FlashlightBrightnessModalSheet
import com.liveglance.app.ui.theme.LiveGlanceTheme

/**
 * Lightweight transparent overlay activity launched directly when tapping the
 * Flashlight Live Update notification or status-bar chip.
 */
class FlashlightSliderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setDimAmount(0f)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        window.isNavigationBarContrastEnforced = false
        setContent {
            LiveGlanceTheme {
                FlashlightBrightnessModalSheet(
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun finish() {
        super.finish()
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
    }
}
