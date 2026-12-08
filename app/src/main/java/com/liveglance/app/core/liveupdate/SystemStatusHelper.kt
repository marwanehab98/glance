package com.liveglance.app.core.liveupdate

import com.liveglance.app.core.util.logOnFailure
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.liveglance.app.engine.listener.LiveGlanceNotificationListener

@Immutable
data class SystemReadiness(
    val postNotificationsGranted: Boolean,
    val promotedLiveUpdatesAllowed: Boolean,
    val notificationListenerEnabled: Boolean,
    val calendarGranted: Boolean,
    val coarseLocationGranted: Boolean,
    val bluetoothConnectGranted: Boolean,
    val exactAlarmsAllowed: Boolean,
    val advancedProtectionEnabled: Boolean
)

object SystemStatusHelper {
    private const val TAG = "SystemStatusHelper"

    fun checkReadiness(context: Context): SystemReadiness {
        val nm = context.getSystemService(NotificationManager::class.java)
        val am = context.getSystemService(AlarmManager::class.java)
        val apm = runCatching {
            context.getSystemService(AdvancedProtectionManager::class.java)
        }.getOrNull()

        return SystemReadiness(
            postNotificationsGranted = hasPerm(context, Manifest.permission.POST_NOTIFICATIONS),
            promotedLiveUpdatesAllowed = runCatching { nm.canPostPromotedNotifications() }.getOrDefault(false),
            notificationListenerEnabled = isNotificationListenerEnabled(context),
            calendarGranted = hasPerm(context, Manifest.permission.READ_CALENDAR),
            coarseLocationGranted = hasPerm(context, Manifest.permission.ACCESS_COARSE_LOCATION),
            bluetoothConnectGranted = hasPerm(context, Manifest.permission.BLUETOOTH_CONNECT),
            exactAlarmsAllowed = runCatching { am.canScheduleExactAlarms() }.getOrDefault(true),
            advancedProtectionEnabled = runCatching { apm?.isAdvancedProtectionEnabled == true }.getOrDefault(false)
        )
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val component = ComponentName(context, LiveGlanceNotificationListener::class.java)
        val nm = context.getSystemService(NotificationManager::class.java)
        val platformGranted = runCatching {
            nm?.isNotificationListenerAccessGranted(component)
        }.getOrNull()
        if (platformGranted != null) return platformGranted

        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val target = component.flattenToString()
        val shortTarget = component.flattenToShortString()
        return enabled.split(":").any { it.equals(target, true) || it.equals(shortTarget, true) }
    }

    fun openPromotedNotificationSettings(context: Context) {
        val primary = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(primary) }
            .logOnFailure(TAG, "openPromotedNotificationSettings primary intent failed")
            .onFailure {
                runCatching { context.startActivity(fallback) }
                    .logOnFailure(TAG, "openPromotedNotificationSettings fallback intent failed")
            }
    }

    fun openNotificationListenerSettings(context: Context) {
        val component = ComponentName(context, LiveGlanceNotificationListener::class.java).flattenToString()
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
            putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(detail) }
            .logOnFailure(TAG, "openNotificationListenerSettings detail intent failed")
            .onFailure {
                runCatching { context.startActivity(fallback) }
                    .logOnFailure(TAG, "openNotificationListenerSettings fallback intent failed")
            }
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = "package:${context.packageName}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .logOnFailure(TAG, "openExactAlarmSettings failed")
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .logOnFailure(TAG, "openAppDetailsSettings failed")
    }

    private fun hasPerm(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
