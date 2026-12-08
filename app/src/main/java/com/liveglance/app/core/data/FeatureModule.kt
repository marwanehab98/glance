package com.liveglance.app.core.data

import androidx.annotation.DrawableRes
import com.liveglance.app.R

enum class ModuleCategory(val label: String) {
    ENVIRONMENT("Environment"),
    LIVE_TRACKING("Live tracking"),
    SCHEDULE_ORDERS("Schedule & orders"),
    DEVICE("Device")
}

enum class FeatureModule(
    val key: String,
    val title: String,
    val subtitle: String,
    val category: ModuleCategory,
    val channelId: String,
    val channelName: String,
    @param:DrawableRes val notifIconRes: Int,
    val dismissOriginalSubtitle: String? = null
) {
    WEATHER(
        key = "weather",
        title = "Weather",
        subtitle = "Rain countdowns & smart daily briefs",
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_weather",
        channelName = "Weather Live Updates",
        notifIconRes = R.drawable.ic_notif_weather
    ),
    AIR_QUALITY(
        key = "air_quality",
        title = "Air quality",
        subtitle = "Alerts when local AQI crosses threshold",
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_aqi",
        channelName = "Air Quality Live Updates",
        notifIconRes = R.drawable.ic_notif_aqi
    ),
    SEVERE_ALERTS(
        key = "severe_alerts",
        title = "Severe weather alerts",
        subtitle = "Extreme weather & official warnings",
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_alerts",
        channelName = "Severe Weather Alerts",
        notifIconRes = R.drawable.ic_notif_alert,
        dismissOriginalSubtitle = "Dismiss mirrored Pixel Weather severe alerts"
    ),
    SPORTS(
        key = "sports",
        title = "Sports",
        subtitle = "Pre-game countdowns & live scores",
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_sports",
        channelName = "Sports Live Updates",
        notifIconRes = R.drawable.ic_notif_sports
    ),
    FINANCE(
        key = "finance",
        title = "Finance",
        subtitle = "Price move alerts & market close brief",
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_finance",
        channelName = "Finance Live Updates",
        notifIconRes = R.drawable.ic_notif_finance
    ),
    TRAVEL(
        key = "travel",
        title = "Travel",
        subtitle = "Calendar flights, manual tracking & gates",
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_travel",
        channelName = "Travel Live Updates",
        notifIconRes = R.drawable.ic_notif_flight,
        dismissOriginalSubtitle = "Dismiss watched airline gate & delay alerts"
    ),
    UPCOMING(
        key = "upcoming",
        title = "Upcoming",
        subtitle = "Calendar countdowns, progress & reminders",
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_upcoming",
        channelName = "Upcoming Events Live Updates",
        notifIconRes = R.drawable.ic_notif_calendar,
        dismissOriginalSubtitle = "Dismiss mirrored Tasks & Calendar reminders"
    ),
    FOOD_ORDERS(
        key = "food_orders",
        title = "Food & household orders",
        subtitle = "Promote delivery & pickup progress",
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_food",
        channelName = "Food Order Live Updates",
        notifIconRes = R.drawable.ic_notif_food,
        dismissOriginalSubtitle = "Dismiss watched delivery app alerts after promotion"
    ),
    PACKAGE_DELIVERY(
        key = "package_delivery",
        title = "Package delivery",
        subtitle = "Promote out-for-delivery & parcel alerts",
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_packages",
        channelName = "Package Delivery Live Updates",
        notifIconRes = R.drawable.ic_notif_package,
        dismissOriginalSubtitle = "Dismiss watched courier alerts after promotion"
    ),
    BEDTIME(
        key = "bedtime",
        title = "Bedtime",
        subtitle = "Upcoming bedtime countdown & next alarm",
        category = ModuleCategory.SCHEDULE_ORDERS,
        channelId = "live_bedtime",
        channelName = "Bedtime Live Updates",
        notifIconRes = R.drawable.ic_notif_bedtime,
        dismissOriginalSubtitle = "Dismiss Google Clock bedtime reminders"
    ),
    CONNECTED_DEVICES(
        key = "connected_devices",
        title = "Connected devices",
        subtitle = "Brief Bluetooth battery & low-battery alert",
        category = ModuleCategory.DEVICE,
        channelId = "live_bluetooth",
        channelName = "Connected Devices Live Updates",
        notifIconRes = R.drawable.ic_notif_bluetooth,
        dismissOriginalSubtitle = "Dismiss companion earbud battery alerts"
    ),
    FLASHLIGHT(
        key = "flashlight",
        title = "Flashlight",
        subtitle = "Active timer, −/+ steps & brightness slider",
        category = ModuleCategory.DEVICE,
        channelId = "live_flashlight",
        channelName = "Flashlight Live Updates",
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
        baseNotificationId + 1 + ((slotKey.hashCode() and 0x7FFFFFFF) % 98)

    fun ownsNotificationId(id: Int): Boolean =
        id in baseNotificationId until (baseNotificationId + 100)

    val usesNotificationListener: Boolean
        get() = dismissOriginalSubtitle != null

    companion object {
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
