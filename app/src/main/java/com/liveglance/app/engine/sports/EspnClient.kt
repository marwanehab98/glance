package com.liveglance.app.engine.sports

import com.liveglance.app.core.network.HttpClient
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant

@Serializable
data class EspnScoreboardResponse(
    val events: List<EspnEvent> = emptyList()
)

@Serializable
data class EspnEvent(
    val id: String = "",
    val name: String = "",
    val shortName: String = "",
    val date: String = "",
    val competitions: List<EspnCompetition> = emptyList(),
    val status: EspnStatus? = null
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
    val score: String = "0",
    val team: EspnTeam = EspnTeam()
)

@Serializable
data class EspnTeam(
    val id: String = "",
    val displayName: String = "",
    val shortDisplayName: String = "",
    val abbreviation: String = ""
)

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
    val startEpochMs: Long
)

object EspnClient {
    const val DEFAULT_BASE_URL = "https://site.api.espn.com"

    val supportedLeagues = listOf(
        LeagueOption("soccer", "eng.1", "Premier League"),
        LeagueOption("soccer", "uefa.champions", "UEFA Champions League"),
        LeagueOption("soccer", "esp.1", "La Liga"),
        LeagueOption("soccer", "ita.1", "Serie A"),
        LeagueOption("soccer", "ger.1", "Bundesliga"),
        LeagueOption("soccer", "egy.1", "Egyptian Premier League"),
        LeagueOption("basketball", "nba", "NBA"),
        LeagueOption("football", "nfl", "NFL"),
        LeagueOption("baseball", "mlb", "MLB"),
        LeagueOption("hockey", "nhl", "NHL")
    )

    fun fetchTeamsForLeague(
        sport: String,
        league: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): List<EspnTeam> = runCatching {
        val url = "$baseUrl/apis/site/v2/sports/$sport/$league/teams?limit=100"
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body.string()
            HttpClient.json.decodeFromString<EspnTeamsResponse>(body)
                .sports.flatMap { it.leagues }.flatMap { it.teams }.map { it.team }
                .filter { it.id.isNotBlank() && it.displayName.isNotBlank() }
        }
    }.getOrDefault(emptyList())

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
    }.getOrNull()

    fun findTeamMatch(scoreboard: EspnScoreboardResponse, espnTeamId: String): MatchSnapshot? {
        for (event in scoreboard.events) {
            val comp = event.competitions.firstOrNull() ?: continue
            val matchesTeam = comp.competitors.any { it.team.id == espnTeamId || it.id == espnTeamId }
            if (!matchesTeam) continue

            val home = comp.competitors.firstOrNull { it.homeAway == "home" } ?: comp.competitors.getOrNull(0) ?: continue
            val away = comp.competitors.firstOrNull { it.homeAway == "away" } ?: comp.competitors.getOrNull(1) ?: continue
            val st = comp.status ?: event.status ?: EspnStatus()
            val startMs = runCatching { Instant.parse(event.date).toEpochMilli() }.getOrDefault(0L)

            return MatchSnapshot(
                eventId = event.id,
                homeAbbr = home.team.abbreviation.ifBlank { home.team.displayName.take(3).uppercase() },
                awayAbbr = away.team.abbreviation.ifBlank { away.team.displayName.take(3).uppercase() },
                homeName = home.team.shortDisplayName.ifBlank { home.team.displayName },
                awayName = away.team.shortDisplayName.ifBlank { away.team.displayName },
                homeScore = home.score.ifBlank { "0" },
                awayScore = away.score.ifBlank { "0" },
                state = st.type.state,
                shortDetail = st.type.shortDetail.ifBlank { st.displayClock },
                startEpochMs = startMs
            )
        }
        return null
    }
}
