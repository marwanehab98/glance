package com.liveglance.app.ui

import com.liveglance.app.core.data.WatchedAppCategory
import kotlinx.serialization.Serializable

@Serializable
sealed interface GlanceRoute {
    @Serializable
    data object Main : GlanceRoute

    @Serializable
    data object SportsConfig : GlanceRoute

    @Serializable
    data object FinanceConfig : GlanceRoute

    @Serializable
    data class WatchedApps(val category: WatchedAppCategory) : GlanceRoute

    @Serializable
    data object FlightTracker : GlanceRoute

    @Serializable
    data object LocalAiModel : GlanceRoute

    @Serializable
    data object TestParser : GlanceRoute

    @Serializable
    data object LearnedRules : GlanceRoute
}
