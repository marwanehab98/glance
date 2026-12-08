package com.liveglance.app.core.liveupdate

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.service.notification.StatusBarNotification
import com.liveglance.app.NotificationRouteActivity
import java.util.concurrent.ConcurrentHashMap

data class DeepLinkTarget(
    val contentIntent: PendingIntent?,
    val viewActionIntent: PendingIntent?,
    val sourcePackage: String,
    val fallbackSettingsAction: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Routes taps on Glance's promoted/mirrored Live Updates back to the original notification's
 * deep link PendingIntent, with resilient fallbacks (safe view action -> source app launcher ->
 * optional system settings screen) if the original PendingIntent was null, one-shot, or canceled
 * after dismissing the source notification.
 */
object NotificationDeepLinkRouter {

    private const val MAX_ENTRIES = 64
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

    private val SAFE_VIEW_KEYWORDS = listOf(
        "open", "view", "track", "details", "show", "status", "boarding", "check in", "check-in",
        "فتح", "عرض", "تتبع", "تفاصيل"
    )
    private val UNSAFE_ACTION_KEYWORDS = listOf(
        "dismiss", "delete", "cancel", "remove", "done", "complete", "mark", "mute", "snooze",
        "reply", "archive", "stop", "إلغاء", "حذف", "تم", "كتم", "غفوة", "رد"
    )

    private val routes = ConcurrentHashMap<String, DeepLinkTarget>()

    fun createRoutePendingIntent(
        context: Context,
        routeKey: String,
        sbn: StatusBarNotification,
        fallbackSettingsAction: String? = null
    ): PendingIntent {
        val notif = sbn.notification
        val target = DeepLinkTarget(
            contentIntent = notif?.contentIntent,
            viewActionIntent = findSafeViewActionIntent(notif?.actions),
            sourcePackage = sbn.packageName,
            fallbackSettingsAction = fallbackSettingsAction
        )
        registerTarget(routeKey, target)

        val intent = Intent(context, NotificationRouteActivity::class.java).apply {
            action = "${NotificationRouteActivity.ACTION_ROUTE_DEEP_LINK}.$routeKey"
            putExtra(NotificationRouteActivity.EXTRA_ROUTE_KEY, routeKey)
            putExtra(NotificationRouteActivity.EXTRA_SOURCE_PACKAGE, sbn.packageName)
            if (!fallbackSettingsAction.isNullOrBlank()) {
                putExtra(NotificationRouteActivity.EXTRA_FALLBACK_ACTION, fallbackSettingsAction)
            }
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        return PendingIntent.getActivity(
            context,
            routeKey.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    internal fun registerTarget(routeKey: String, target: DeepLinkTarget) {
        pruneStale()
        routes[routeKey] = target
    }

    internal fun resolveTarget(routeKey: String): DeepLinkTarget? = routes[routeKey]

    internal fun findSafeViewActionIntent(actions: Array<Notification.Action>?): PendingIntent? {
        if (actions.isNullOrEmpty()) return null
        return actions.firstOrNull { action ->
            val pi = action.actionIntent ?: return@firstOrNull false
            if (!action.remoteInputs.isNullOrEmpty()) return@firstOrNull false
            val title = action.title?.toString()?.trim()?.lowercase().orEmpty()
            if (title.isBlank()) return@firstOrNull false
            val isUnsafe = UNSAFE_ACTION_KEYWORDS.any { title.contains(it) }
            val isSafeView = SAFE_VIEW_KEYWORDS.any { title.contains(it) }
            !isUnsafe && isSafeView && pi.isActivity
        }?.actionIntent
    }

    internal fun clearForTests() {
        routes.clear()
    }

    private fun pruneStale() {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        routes.entries.removeIf { it.value.createdAtMs < cutoff }
        if (routes.size >= MAX_ENTRIES) {
            val oldestKey = routes.entries.minByOrNull { it.value.createdAtMs }?.key
            if (oldestKey != null) routes.remove(oldestKey)
        }
    }
}
