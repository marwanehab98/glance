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
    val baseNotificationId: Int,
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
        baseNotificationId = 1001,
        notifIconRes = R.drawable.ic_notif_weather
    ),
    AIR_QUALITY(
        key = "air_quality",
        title = "Air quality",
        subtitle = "Alerts when local AQI crosses threshold",
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_aqi",
        channelName = "Air Quality Live Updates",
        baseNotificationId = 1006,
        notifIconRes = R.drawable.ic_notif_aqi
    ),
    SEVERE_ALERTS(
        key = "severe_alerts",
        title = "Severe weather alerts",
        subtitle = "Extreme weather & official warnings",
        category = ModuleCategory.ENVIRONMENT,
        channelId = "live_alerts",
        channelName = "Severe Weather Alerts",
        baseNotificationId = 1007,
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
        baseNotificationId = 1004,
        notifIconRes = R.drawable.ic_notif_sports
    ),
    FINANCE(
        key = "finance",
        title = "Finance",
        subtitle = "Price move alerts & market close brief",
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_finance",
        channelName = "Finance Live Updates",
        baseNotificationId = 1005,
        notifIconRes = R.drawable.ic_notif_finance
    ),
    TRAVEL(
        key = "travel",
        title = "Travel",
        subtitle = "Calendar flights, manual tracking & gates",
        category = ModuleCategory.LIVE_TRACKING,
        channelId = "live_travel",
        channelName = "Travel Live Updates",
        baseNotificationId = 1016,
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
        baseNotificationId = 1009,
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
        baseNotificationId = 1011,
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
        baseNotificationId = 1012,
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
        baseNotificationId = 1017,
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
        baseNotificationId = 1021,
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
        baseNotificationId = 1024,
        notifIconRes = R.drawable.ic_notif_flashlight
    );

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
