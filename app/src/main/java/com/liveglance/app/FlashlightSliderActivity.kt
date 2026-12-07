package com.liveglance.app

import android.os.Bundle
import androidx.activity.ComponentActivity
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
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        setContent {
            LiveGlanceTheme {
                FlashlightBrightnessModalSheet(
                    onDismiss = { finish() }
                )
            }
        }
    }
}
