package com.liveglance.app.core.data

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Keep
@Serializable
enum class WatchedAppCategory(val key: String) {
    FOOD("FOOD"),
    PACKAGE("PACKAGE"),
    AIRLINE("AIRLINE");

    companion object {
        fun fromKey(key: String): WatchedAppCategory? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}

@Immutable
@Entity(tableName = "sports_teams")
data class SportsTeamEntity(
    @PrimaryKey val id: String, // e.g. "soccer:eng.1:364"
    val sport: String,          // e.g. "soccer", "basketball", "football"
    val league: String,         // e.g. "eng.1", "uefa.champions", "nba"
    val espnTeamId: String,
    val displayName: String,
    val abbreviation: String
)

@Immutable
@Entity(tableName = "finance_tickers")
data class FinanceTickerEntity(
    @PrimaryKey val symbol: String, // e.g. "AAPL"
    val displayName: String,
    val lastPrice: Double = 0.0,
    val lastChangePercent: Double = 0.0,
    val lastUpdatedMs: Long = 0L
)

@Immutable
@Entity(tableName = "watched_apps", primaryKeys = ["packageName", "category"])
data class WatchedAppEntity(
    val packageName: String,
    val appName: String,
    val category: String // "FOOD", "PACKAGE", "AIRLINE"
)

@Immutable
@Entity(tableName = "tracked_flights")
data class TrackedFlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val flightNumber: String,
    val origin: String,
    val destination: String,
    val departureEpochMs: Long,
    val arrivalEpochMs: Long,
    val gate: String = "",
    val terminal: String = "",
    val status: String = "Scheduled",
    val source: String = "MANUAL" // "MANUAL" or "CALENDAR"
)

@Immutable
@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val moduleKey: String,
    val title: String,
    val body: String,
    val chipText: String,
    val templateType: String, // "METRIC", "PROGRESS", "BIG_TEXT", "STANDARD"
    val sourceApp: String = "Glance",
    val timestampMs: Long,
    val active: Boolean = true,
    val notificationId: Int
)

@Immutable
@Entity(tableName = "dismissed_alerts")
data class DismissedAlertEntity(
    @PrimaryKey val dedupKey: String,
    val dismissedAtMs: Long,
    val expiresAtMs: Long
)

/**
 * Placeholder template learned from an on-device LLM verdict (or synthesized deterministically) so
 * future notifications from the same `(packageName, category)` can be classified without waking the LLM.
 * Lives in `liveglance.db`, which is excluded from cloud backup, so samples never leave the device.
 */
@Immutable
@Entity(
    tableName = "notification_rules",
    indices = [
        Index(value = ["packageName", "category", "enabled"]),
        Index(
            value = ["packageName", "category", "titleTemplate", "bodyTemplate", "channelId", "hasBigPicture"],
            unique = true
        )
    ]
)
data class NotificationRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appName: String,
    val category: String,                // "FOOD", "PACKAGE", "AIRLINE"
    val isLiveUpdate: Boolean,
    val stage: String,                   // e.g. "ON_THE_WAY", "BOARDING", or "NONE"
    val titleTemplate: String,
    val bodyTemplate: String,
    val channelId: String = "",          // "" = unconstrained; non-empty = exact match required
    val hasBigPicture: Int = -1,         // -1 = any, 0 = false required, 1 = true required
    val source: String = "LLM_TEMPLATE", // "LLM_TEMPLATE" or "DETERMINISTIC"
    val modelId: String = "",
    val sampleTitle: String = "",
    val sampleBody: String = "",
    val enabled: Boolean = true,
    val hitCount: Long = 0,
    val createdAtMs: Long,
    val lastMatchedAtMs: Long = 0
)
