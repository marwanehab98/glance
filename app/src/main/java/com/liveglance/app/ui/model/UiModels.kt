package com.liveglance.app.ui.model

import androidx.compose.runtime.Immutable
import com.liveglance.app.core.data.ActivityLogEntity
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.FinanceTickerEntity
import com.liveglance.app.core.data.NotificationRuleEntity
import com.liveglance.app.core.data.SportsTeamEntity
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.core.network.ApiResult
import com.liveglance.app.engine.ai.NotificationRuleCache
import com.liveglance.app.engine.finance.YahooSearchQuote
import com.liveglance.app.engine.sports.EspnTeam
import com.liveglance.app.engine.sports.TeamSearchResult

/*
 * Stable, UI-only models. Room `*Entity` rows and network DTOs never cross into `@Composable`
 * signatures: ViewModels map them through the pure `toUi()` functions below so persistence or
 * wire-format changes cannot silently break Compose stability or screen contracts.
 */

@Immutable
data class ActivityLogUi(
    val id: Long,
    val moduleKey: String,
    val title: String,
    val body: String,
    val chipText: String,
    val templateType: String,
    val sourceApp: String,
    val timestampMs: Long,
    val active: Boolean,
    val notificationId: Int
) {
    val module: FeatureModule? get() = FeatureModule.fromKey(moduleKey)
}

@Immutable
data class SportsTeamUi(
    val id: String,
    val sport: String,
    val league: String,
    val espnTeamId: String,
    val displayName: String,
    val abbreviation: String
)

@Immutable
data class TeamSearchUi(
    val espnTeamId: String,
    val displayName: String,
    val abbreviation: String,
    val sport: String,
    val league: String,
    val leagueLabel: String,
    val logoUrl: String
)

@Immutable
data class LeagueTeamUi(
    val id: String,
    val displayName: String,
    val abbreviation: String,
    val logoUrl: String
)

@Immutable
data class FinanceTickerUi(
    val symbol: String,
    val displayName: String,
    val lastPrice: Double,
    val lastChangePercent: Double,
    val lastUpdatedMs: Long
)

@Immutable
data class TickerSearchUi(
    val symbol: String,
    val displayName: String,
    val exchange: String,
    val quoteType: String
)

@Immutable
data class WatchedAppUi(
    val packageName: String,
    val appName: String,
    val category: WatchedAppCategory?
)

@Immutable
data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

@Immutable
data class TrackedFlightUi(
    val id: Long,
    val flightNumber: String,
    val origin: String,
    val destination: String,
    val departureEpochMs: Long,
    val arrivalEpochMs: Long,
    val gate: String,
    val terminal: String,
    val status: String,
    val source: String
)

/** UI projection of a learned notification rule (`NotificationRuleEntity` never reaches Compose). */
@Immutable
data class NotificationRuleUi(
    val id: Long,
    val packageName: String,
    val appName: String,
    val category: WatchedAppCategory?,
    val isLiveUpdate: Boolean,
    val stage: String,
    val titleTemplate: String,
    val bodyTemplate: String,
    val channelId: String,
    val source: String,
    val modelId: String,
    val sampleTitle: String,
    val sampleBody: String,
    val enabled: Boolean,
    val hitCount: Long,
    val createdAtMs: Long,
    val lastMatchedAtMs: Long
) {
    val isSandbox: Boolean get() = NotificationRuleCache.isSandboxPackage(packageName)
    val isAiTemplate: Boolean get() = source == NotificationRuleCache.SOURCE_LLM_TEMPLATE
}

/** Aggregate learned-rule cache stats for the On-device AI screen. */
@Immutable
data class RuleCacheSummary(
    val ruleCount: Int = 0,
    val totalHits: Long = 0
)

@Immutable
data class HomeModuleCounts(
    val sports: Int = 0,
    val tickers: Int = 0,
    val foodApps: Int = 0,
    val packageApps: Int = 0,
    val flights: Int = 0
)

fun ActivityLogEntity.toUi() = ActivityLogUi(
    id = id,
    moduleKey = moduleKey,
    title = title,
    body = body,
    chipText = chipText,
    templateType = templateType,
    sourceApp = sourceApp,
    timestampMs = timestampMs,
    active = active,
    notificationId = notificationId
)

fun SportsTeamEntity.toUi() = SportsTeamUi(
    id = id,
    sport = sport,
    league = league,
    espnTeamId = espnTeamId,
    displayName = displayName,
    abbreviation = abbreviation
)

fun TeamSearchResult.toUi() = TeamSearchUi(
    espnTeamId = espnTeamId,
    displayName = displayName,
    abbreviation = abbreviation,
    sport = sport,
    league = league,
    leagueLabel = leagueLabel,
    logoUrl = logoUrl
)

fun EspnTeam.toUi() = LeagueTeamUi(
    id = id,
    displayName = displayName,
    abbreviation = abbreviation,
    logoUrl = resolvedLogoUrl
)

fun FinanceTickerEntity.toUi() = FinanceTickerUi(
    symbol = symbol,
    displayName = displayName,
    lastPrice = lastPrice,
    lastChangePercent = lastChangePercent,
    lastUpdatedMs = lastUpdatedMs
)

fun YahooSearchQuote.toUi() = TickerSearchUi(
    symbol = symbol,
    displayName = shortname.ifBlank { longname.ifBlank { symbol } },
    exchange = exchange,
    quoteType = quoteType
)

fun WatchedAppEntity.toUi() = WatchedAppUi(
    packageName = packageName,
    appName = appName,
    category = WatchedAppCategory.fromKey(category)
)

fun NotificationRuleEntity.toUi() = NotificationRuleUi(
    id = id,
    packageName = packageName,
    appName = appName,
    category = WatchedAppCategory.fromKey(category),
    isLiveUpdate = isLiveUpdate,
    stage = stage,
    titleTemplate = titleTemplate,
    bodyTemplate = bodyTemplate,
    channelId = channelId,
    source = source,
    modelId = modelId,
    sampleTitle = sampleTitle,
    sampleBody = sampleBody,
    enabled = enabled,
    hitCount = hitCount,
    createdAtMs = createdAtMs,
    lastMatchedAtMs = lastMatchedAtMs
)

fun List<NotificationRuleEntity>.toRuleCacheSummary() = RuleCacheSummary(
    ruleCount = size,
    totalHits = sumOf { it.hitCount }
)

fun TrackedFlightEntity.toUi() = TrackedFlightUi(
    id = id,
    flightNumber = flightNumber,
    origin = origin,
    destination = destination,
    departureEpochMs = departureEpochMs,
    arrivalEpochMs = arrivalEpochMs,
    gate = gate,
    terminal = terminal,
    status = status,
    source = source
)

/** Typed, localizable load/search failure surfaced by feature ViewModels. */
@Immutable
sealed interface LoadError {
    data class Http(val code: Int) : LoadError
    data object Network : LoadError
}

fun ApiResult<*>.toLoadError(): LoadError? = when (this) {
    is ApiResult.Success -> null
    is ApiResult.HttpError -> LoadError.Http(code)
    is ApiResult.NetworkError -> LoadError.Network
}
