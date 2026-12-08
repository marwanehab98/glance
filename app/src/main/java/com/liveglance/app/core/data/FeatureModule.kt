package com.liveglance.app.core.data

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.liveglance.app.R

enum class ModuleCategory(@param:StringRes val labelRes: Int) {
    ENVIRONMENT(R.string.category_environment),
    LIVE_TRACKING(R.string.category_live_tracking),
    SCHEDULE_ORDERS(R.string.category_schedule_orders),
    DEVICE(R.string.category_device)
}

enum class FeatureModule(
    val key: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val subtitleRes: Int,
    val category: ModuleCategory,
    val channelId: String,
    @param:StringRes val channelNameRes: Int,
    @param:DrawableRes val notifIconRes: Int,
    @param:StringRes val dismissOriginalSubtitleRes: Int? = null
) {
    WEATHER(
        key = "weather",
        titleRes = R.string.module_weather_title,
        subtitleRes = R.string.module_weather_subtitle,
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_weather",
        channelNameRes = R.string.module_weather_channel,
        notifIconRes = R.drawable.ic_notif_weather
    ),
    AIR_QUALITY(
        key = "air_quality",
        titleRes = R.string.module_air_quality_title,
        subtitleRes = R.string.module_air_quality_subtitle,
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_aqi",
        channelNameRes = R.string.module_air_quality_channel,
        notifIconRes = R.drawable.ic_notif_aqi
    ),
    SEVERE_ALERTS(
        key = "severe_alerts",
        titleRes = R.string.module_severe_alerts_title,
        subtitleRes = R.string.module_severe_alerts_subtitle,
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_alerts",
        channelNameRes = R.string.module_severe_alerts_channel,
        notifIconRes = R.drawable.ic_notif_alert,
        dismissOriginalSubtitleRes = R.string.module_severe_alerts_dismiss
    ),
    SPORTS(
        key = "sports",
        titleRes = R.string.module_sports_title,
        subtitleRes = R.string.module_sports_subtitle,
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_sports",
        channelNameRes = R.string.module_sports_channel,
        notifIconRes = R.drawable.ic_notif_sports
    ),
    FINANCE(
        key = "finance",
        titleRes = R.string.module_finance_title,
        subtitleRes = R.string.module_finance_subtitle,
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_finance",
        channelNameRes = R.string.module_finance_channel,
        notifIconRes = R.drawable.ic_notif_finance
    ),
    TRAVEL(
        key = "travel",
        titleRes = R.string.module_travel_title,
        subtitleRes = R.string.module_travel_subtitle,
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_travel",
        channelNameRes = R.string.module_travel_channel,
        notifIconRes = R.drawable.ic_notif_flight,
        dismissOriginalSubtitleRes = R.string.module_travel_dismiss
    ),
    UPCOMING(
        key = "upcoming",
        titleRes = R.string.module_upcoming_title,
        subtitleRes = R.string.module_upcoming_subtitle,
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_upcoming",
        channelNameRes = R.string.module_upcoming_channel,
        notifIconRes = R.drawable.ic_notif_calendar,
        dismissOriginalSubtitleRes = R.string.module_upcoming_dismiss
    ),
    FOOD_ORDERS(
        key = "food_orders",
        titleRes = R.string.module_food_orders_title,
        subtitleRes = R.string.module_food_orders_subtitle,
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_food",
        channelNameRes = R.string.module_food_orders_channel,
        notifIconRes = R.drawable.ic_notif_food,
        dismissOriginalSubtitleRes = R.string.module_food_orders_dismiss
    ),
    PACKAGE_DELIVERY(
        key = "package_delivery",
        titleRes = R.string.module_package_delivery_title,
        subtitleRes = R.string.module_package_delivery_subtitle,
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_packages",
        channelNameRes = R.string.module_package_delivery_channel,
        notifIconRes = R.drawable.ic_notif_package,
        dismissOriginalSubtitleRes = R.string.module_package_delivery_dismiss
    ),
    BEDTIME(
        key = "bedtime",
        titleRes = R.string.module_bedtime_title,
        subtitleRes = R.string.module_bedtime_subtitle,
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_bedtime",
        channelNameRes = R.string.module_bedtime_channel,
        notifIconRes = R.drawable.ic_notif_bedtime,
        dismissOriginalSubtitleRes = R.string.module_bedtime_dismiss
    ),
    CONNECTED_DEVICES(
        key = "connected_devices",
        titleRes = R.string.module_connected_devices_title,
        subtitleRes = R.string.module_connected_devices_subtitle,
        category = ModuleCategory.DEVICE,
        channelId = "live_bluetooth",
        channelNameRes = R.string.module_connected_devices_channel,
        notifIconRes = R.drawable.ic_notif_bluetooth,
        dismissOriginalSubtitleRes = R.string.module_connected_devices_dismiss
    ),
    FLASHLIGHT(
        key = "flashlight",
        titleRes = R.string.module_flashlight_title,
        subtitleRes = R.string.module_flashlight_subtitle,
        category = ModuleCategory.DEVICE,
        channelId = "live_flashlight",
        channelNameRes = R.string.module_flashlight_channel,
        notifIconRes = R.drawable.ic_notif_flashlight
    );

    /** Disjoint 100-slot notification ID namespace per module (1100..2299). */
    val baseNotificationId: Int
        get() = 1100 + ordinal * 100

    /** Dedicated slot for mirrored external-app alerts so local workers never erase them. */
    val mirroredNotificationId: Int
        get() = baseNotificationId + 99

    /** Deterministic dynamic slot inside this module's exclusive block (base+1..base+98). */
    fun notificationIdFor(slotKey: String): Int =
        baseNotificationId + 1 + ((slotKey.hashCode() and Int.MAX_VALUE) % DYNAMIC_SLOT_COUNT)

    fun ownsNotificationId(id: Int): Boolean =
        id in baseNotificationId until (baseNotificationId + 100)

    val usesNotificationListener: Boolean
        get() = dismissOriginalSubtitleRes != null

    companion object {
        /** Dynamic slots base+1..base+98; base+99 is reserved for mirrored alerts. */
        private const val DYNAMIC_SLOT_COUNT = 98

        val listenerDependentModules: List<FeatureModule> = listOf(
            FOOD_ORDERS,
            PACKAGE_DELIVERY,
            TRAVEL,
            BEDTIME,
            SEVERE_ALERTS,
            UPCOMING,
            CONNECTED_DEVICES
        )

        fun fromKey(key: String): FeatureModule? = entries.find { it.key == key }
    }
}
