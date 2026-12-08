package com.liveglance.app.engine.sports

import com.liveglance.app.core.util.logOnFailure
import com.liveglance.app.core.util.GlanceLog
import androidx.compose.runtime.Immutable
import com.liveglance.app.core.network.ApiResult
import com.liveglance.app.core.network.HttpClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.time.Instant
import java.util.Locale

@Serializable
data class EspnScoreboardResponse(
    val events: List<EspnEvent> = emptyList()
)

@Serializable
data class EspnTeamDetailResponse(
    val team: EspnTeamDetail? = null
)

@Serializable
data class EspnTeamDetail(
    val id: String = "",
    val displayName: String = "",
    val nextEvent: List<EspnEvent> = emptyList()
)

@Serializable
data class EspnEvent(
    val id: String = "",
    val name: String = "",
    val shortName: String = "",
    val date: String = "",
    val competitions: List<EspnCompetition> = emptyList(),
    val status: EspnStatus? = null,
    val league: EspnEventLeague? = null
)

@Serializable
data class EspnEventLeague(
    val name: String = "",
    val slug: String = ""
)

@Serializable
data class EspnCompetition(
    val competitors: List<EspnCompetitor> = emptyList(),
    val status: EspnStatus? = null
)

@Serializable
data class EspnCompetitor(
    val id: String = "",
    val homeAway: String = "",
    val score: JsonElement? = null,
    val team: EspnTeam = EspnTeam()
) {
    val resolvedScore: String
        get() = when (val s = score) {
            is JsonPrimitive -> s.contentOrNull.orEmpty()
            is JsonObject -> s["displayValue"]?.jsonPrimitive?.contentOrNull
                ?: s["value"]?.jsonPrimitive?.contentOrNull
                ?: ""
            else -> ""
        }
}

@Serializable
data class EspnLogo(
    val href: String = ""
)

@Immutable
@Serializable
data class EspnTeam(
    val id: String = "",
    val displayName: String = "",
    val shortDisplayName: String = "",
    val abbreviation: String = "",
    val logo: String = "",
    val logos: List<EspnLogo> = emptyList(),
    val color: String = ""
) {
    val resolvedLogoUrl: String
        get() = logo.ifBlank { logos.firstOrNull { it.href.isNotBlank() }?.href.orEmpty() }
}

@Serializable
data class EspnStatus(
    val displayClock: String = "",
    val period: Int = 0,
    val type: EspnStatusType = EspnStatusType()
)

@Serializable
data class EspnStatusType(
    val state: String = "pre", // "pre", "in", "post"
    val completed: Boolean = false,
    val shortDetail: String = ""
)

@Serializable
data class EspnTeamsResponse(
    val sports: List<EspnSportGroup> = emptyList()
)

@Serializable
data class EspnSportGroup(
    val leagues: List<EspnLeagueGroup> = emptyList()
)

@Serializable
data class EspnLeagueGroup(
    val teams: List<EspnTeamWrapper> = emptyList()
)

@Serializable
data class EspnTeamWrapper(
    val team: EspnTeam = EspnTeam()
)

@Serializable
data class EspnGlobalSearchResponse(
    val items: List<EspnSearchItem> = emptyList()
)

@Serializable
data class EspnSearchItem(
    val id: String = "",
    val displayName: String = "",
    val abbreviation: String = "",
    val sport: String = "",
    val league: String? = null,
    val logo: String? = null,
    val logos: List<EspnLogo> = emptyList()
) {
    val resolvedLogoUrl: String
        get() = logo.orEmpty().ifBlank { logos.firstOrNull { it.href.isNotBlank() }?.href.orEmpty() }
}

@Immutable
data class TeamSearchResult(
    val espnTeamId: String,
    val displayName: String,
    val abbreviation: String,
    val sport: String,
    val league: String, // "all" for soccer so one follow tracks every competition
    val leagueLabel: String,
    val logoUrl: String = ""
)

@Immutable
data class LeagueOption(
    val sport: String,
    val league: String,
    val label: String
)

data class MatchSnapshot(
    val eventId: String,
    val homeAbbr: String,
    val awayAbbr: String,
    val homeName: String,
    val awayName: String,
    val homeScore: String,
    val awayScore: String,
    val state: String, // "pre", "in", "post"
    val shortDetail: String,
    val startEpochMs: Long,
    val homeLogoUrl: String = "",
    val awayLogoUrl: String = "",
    val homeColorHex: String = "",
    val awayColorHex: String = "",
    val competitionName: String = ""
)

object EspnClient {
    const val FALLBACK_ABBREVIATION_CHARS = 3
    private const val TAG = "EspnClient"
    const val DEFAULT_BASE_URL = "https://site.api.espn.com"
    const val DEFAULT_SEARCH_BASE_URL = "https://site.web.api.espn.com"
    const val ALL_COMPETITIONS_LEAGUE = "all"

    fun normalizedLeagueForStorage(sport: String, league: String): String =
        if (sport.equals("soccer", ignoreCase = true)) ALL_COMPETITIONS_LEAGUE else league

    val supportedLeagues = listOf(
        LeagueOption("soccer", "eng.1", "Premier League"),
        LeagueOption("soccer", "uefa.champions", "UEFA Champions League"),
        LeagueOption("soccer", "uefa.europa", "UEFA Europa League"),
        LeagueOption("soccer", "caf.champions", "CAF Champions League"),
        LeagueOption("soccer", "caf.confed", "CAF Confederation Cup"),
        LeagueOption("soccer", "caf.nations", "AFCON"),
        LeagueOption("soccer", "esp.1", "La Liga"),
        LeagueOption("soccer", "ita.1", "Serie A"),
        LeagueOption("soccer", "ger.1", "Bundesliga"),
        LeagueOption("soccer", "fra.1", "Ligue 1"),
        LeagueOption("soccer", "ksa.1", "Saudi Pro League"),
        LeagueOption("soccer", "fifa.world", "FIFA World Cup"),
        LeagueOption("basketball", "nba", "NBA"),
        LeagueOption("football", "nfl", "NFL"),
        LeagueOption("baseball", "mlb", "MLB"),
        LeagueOption("hockey", "nhl", "NHL")
    )

    /**
     * Searches ESPN's global team catalog across all sports & competitions without relying on hardcoded leagues.
     */
    fun searchTeamsGlobal(
        query: String,
        client: OkHttpClient = HttpClient.okHttp,
        searchBaseUrl: String = DEFAULT_SEARCH_BASE_URL
    ): List<TeamSearchResult> = when (val res = searchTeamsGlobalResult(query, client, searchBaseUrl)) {
        is ApiResult.Success -> res.data
        else -> emptyList()
    }

    @Suppress("TooGenericExceptionCaught")
    fun searchTeamsGlobalResult(
        query: String,
        client: OkHttpClient = HttpClient.okHttp,
        searchBaseUrl: String = DEFAULT_SEARCH_BASE_URL
    ): ApiResult<List<TeamSearchResult>> = try {
        val clean = query.trim()
        if (clean.length < 2) {
            ApiResult.Success(emptyList())
        } else {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = "$searchBaseUrl/apis/common/v3/search?query=$encoded&type=team&limit=20"
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    ApiResult.HttpError(resp.code, "ESPN search failed (HTTP ${resp.code})")
                } else {
                    val body = resp.body.string()
                    val items = HttpClient.json.decodeFromString<EspnGlobalSearchResponse>(body).items
                        .filter { it.id.isNotBlank() && it.displayName.isNotBlank() && it.sport.isNotBlank() }
                        .mapNotNull { item ->
                            val rawLeague = item.league.orEmpty()
                            if (!item.sport.equals("soccer", ignoreCase = true) && rawLeague.isBlank()) {
                                return@mapNotNull null
                            }
                            val storedLeague = normalizedLeagueForStorage(item.sport, rawLeague)
                            val label = if (storedLeague == ALL_COMPETITIONS_LEAGUE) {
                                val primaryHint = rawLeague.uppercase(Locale.ROOT).takeIf { it.isNotBlank() }
                                if (primaryHint != null) "Soccer · All competitions ($primaryHint)" else "Soccer · All competitions"
                            } else {
                                "${item.sport.replaceFirstChar { it.titlecase(Locale.ROOT) }} · ${rawLeague.uppercase(Locale.ROOT)}"
                            }
                            TeamSearchResult(
                                espnTeamId = item.id,
                                displayName = item.displayName,
                                abbreviation = item.abbreviation.ifBlank {
                                    item.displayName.take(FALLBACK_ABBREVIATION_CHARS).uppercase(Locale.ROOT)
                                },
                                sport = item.sport.lowercase(Locale.ROOT),
                                league = storedLeague,
                                leagueLabel = label,
                                logoUrl = item.resolvedLogoUrl
                            )
                        }
                        .distinctBy { "${it.sport}:${it.espnTeamId}" }
                    ApiResult.Success(items)
                }
            }
        }
    } catch (e: Exception) {
        GlanceLog.w(TAG, "searchTeamsGlobal failed: ${e.message}")
        ApiResult.NetworkError(e.message ?: "Network error searching teams")
    }

    fun fetchTeamsForLeague(
        sport: String,
        league: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): List<EspnTeam> = when (val res = fetchTeamsForLeagueResult(sport, league, client, baseUrl)) {
        is ApiResult.Success -> res.data
        else -> emptyList()
    }

    @Suppress("TooGenericExceptionCaught")
    fun fetchTeamsForLeagueResult(
        sport: String,
        league: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): ApiResult<List<EspnTeam>> = try {
        val url = "$baseUrl/apis/site/v2/sports/$sport/$league/teams?limit=100"
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                ApiResult.HttpError(resp.code, "Could not load league (HTTP ${resp.code})")
            } else {
                val body = resp.body.string()
                val teams = HttpClient.json.decodeFromString<EspnTeamsResponse>(body)
                    .sports.flatMap { it.leagues }.flatMap { it.teams }.map { it.team }
                    .filter { it.id.isNotBlank() && it.displayName.isNotBlank() }
                ApiResult.Success(teams)
            }
        }
    } catch (e: Exception) {
        GlanceLog.w(TAG, "fetchTeamsForLeague failed: ${e.message}")
        ApiResult.NetworkError(e.message ?: "Network error loading league")
    }

    fun fetchScoreboard(
        sport: String,
        league: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): EspnScoreboardResponse? = runCatching {
        val url = "$baseUrl/apis/site/v2/sports/$sport/$league/scoreboard"
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            HttpClient.json.decodeFromString<EspnScoreboardResponse>(resp.body.string())
        }
    }.logOnFailure(TAG, "fetchScoreboard failed").getOrNull()

    /**
     * Fetches the next scheduled/live event for a soccer team across ALL ESPN competitions
     * using /sports/soccer/all/teams/{teamId}.
     */
    fun fetchSoccerTeamNextMatch(
        espnTeamId: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): MatchSnapshot? = runCatching {
        val url = "$baseUrl/apis/site/v2/sports/soccer/all/teams/$espnTeamId"
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val detail = HttpClient.json.decodeFromString<EspnTeamDetailResponse>(resp.body.string())
            val event = detail.team?.nextEvent?.firstOrNull() ?: return null
            eventToSnapshot(event)
        }
    }.logOnFailure(TAG, "fetchSoccerTeamNextMatch failed").getOrNull()

    @Suppress("LoopWithTooManyJumpStatements")
    fun findTeamMatch(scoreboard: EspnScoreboardResponse, espnTeamId: String): MatchSnapshot? {
        for (event in scoreboard.events) {
            val comp = event.competitions.firstOrNull() ?: continue
            val matchesTeam = comp.competitors.any { it.team.id == espnTeamId || it.id == espnTeamId }
            if (!matchesTeam) continue
            return eventToSnapshot(event)
        }
        return null
    }

    private fun eventToSnapshot(event: EspnEvent): MatchSnapshot? {
        val comp = event.competitions.firstOrNull() ?: return null
        val home = comp.competitors.firstOrNull { it.homeAway == "home" } ?: comp.competitors.getOrNull(0) ?: return null
        val away = comp.competitors.firstOrNull { it.homeAway == "away" } ?: comp.competitors.getOrNull(1) ?: return null
        val st = comp.status ?: event.status ?: EspnStatus()
        val startMs = runCatching { Instant.parse(event.date).toEpochMilli() }.getOrDefault(0L)

        return MatchSnapshot(
            eventId = event.id,
            homeAbbr = home.team.abbreviation.ifBlank { home.team.displayName.take(FALLBACK_ABBREVIATION_CHARS).uppercase(Locale.ROOT) },
            awayAbbr = away.team.abbreviation.ifBlank { away.team.displayName.take(FALLBACK_ABBREVIATION_CHARS).uppercase(Locale.ROOT) },
            homeName = home.team.shortDisplayName.ifBlank { home.team.displayName },
            awayName = away.team.shortDisplayName.ifBlank { away.team.displayName },
            homeScore = home.resolvedScore.ifBlank { "0" },
            awayScore = away.resolvedScore.ifBlank { "0" },
            state = st.type.state,
            shortDetail = st.type.shortDetail.ifBlank { st.displayClock },
            startEpochMs = startMs,
            homeLogoUrl = home.team.resolvedLogoUrl,
            awayLogoUrl = away.team.resolvedLogoUrl,
            homeColorHex = home.team.color,
            awayColorHex = away.team.color,
            competitionName = event.league?.name.orEmpty()
        )
    }
}
