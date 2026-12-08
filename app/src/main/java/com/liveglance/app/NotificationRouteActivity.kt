package com.liveglance.app

import com.liveglance.app.core.util.logOnFailure
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.liveglance.app.core.liveupdate.NotificationDeepLinkRouter

/**
 * Zero-animation transparent router Activity invoked directly by SystemUI when tapping a
 * promoted/mirrored Live Update. Because it is a foreground Activity launched by the user's tap,
 * it cleanly forwards the original notification's deep link PendingIntent with BAL permission
 * and falls back to launching the source app if the PendingIntent was null or canceled.
 */
class NotificationRouteActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        routeFromIntent(intent)
        finish()
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
    }

    internal fun routeFromIntent(launchIntent: Intent?) {
        val routeKey = launchIntent?.getStringExtra(EXTRA_ROUTE_KEY).orEmpty()
        val sourcePackage = launchIntent?.getStringExtra(EXTRA_SOURCE_PACKAGE)
            ?: NotificationDeepLinkRouter.resolveTarget(routeKey)?.sourcePackage
        val fallbackAction = launchIntent?.getStringExtra(EXTRA_FALLBACK_ACTION)
            ?: NotificationDeepLinkRouter.resolveTarget(routeKey)?.fallbackSettingsAction

        val target = if (routeKey.isNotBlank()) NotificationDeepLinkRouter.resolveTarget(routeKey) else null

        // Tier 1: Exact original notification deep link PendingIntent
        if (trySendPendingIntent(target?.contentIntent)) return

        // Tier 2: Original notification's safe "View / Track / Open" action PendingIntent
        if (trySendPendingIntent(target?.viewActionIntent)) return

        // Tier 3: Source app launcher intent (survives process restart & canceled one-shot intents)
        if (!sourcePackage.isNullOrBlank()) {
            val appLaunch = runCatching {
                packageManager.getLaunchIntentForPackage(sourcePackage)
            }.logOnFailure(TAG, "getLaunchIntentForPackage($sourcePackage) failed").getOrNull()
            if (appLaunch != null) {
                appLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { startActivity(appLaunch) }.logOnFailure(TAG, "Source app launch failed").isSuccess) return
            }
        }

        // Tier 4: Optional system settings screen (e.g. Bluetooth settings for headless companion apps)
        if (!fallbackAction.isNullOrBlank()) {
            val settingsIntent = Intent(fallbackAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { startActivity(settingsIntent) }.logOnFailure(TAG, "Settings fallback failed").isSuccess) return
        }

        // Final fallback: open Glance
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            )
        }.logOnFailure(TAG, "MainActivity fallback launch failed")
    }

    private fun trySendPendingIntent(pendingIntent: PendingIntent?): Boolean {
        if (pendingIntent == null) return false
        return runCatching {
            val options = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                )
                .toBundle()
            pendingIntent.send(this, 0, null, null, null, null, options)
            true
        }.logOnFailure(TAG, "PendingIntent deep link send failed").getOrDefault(false)
    }

    companion object {
        private const val TAG = "NotificationRouteActivity"
        const val ACTION_ROUTE_DEEP_LINK = "com.liveglance.app.action.ROUTE_DEEP_LINK"
        const val EXTRA_ROUTE_KEY = "route_key"
        const val EXTRA_SOURCE_PACKAGE = "source_package"
        const val EXTRA_FALLBACK_ACTION = "fallback_action"
    }
}
