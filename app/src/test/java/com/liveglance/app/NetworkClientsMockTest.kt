package com.liveglance.app

import com.liveglance.app.core.network.HttpClient
import com.liveglance.app.engine.finance.YahooFinanceClient
import com.liveglance.app.engine.sports.EspnClient
import com.liveglance.app.engine.weather.WeatherWorker
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NetworkClientsMockTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun parsesOpenMeteoForecastAndAqiAndResistsErrors() {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "current": {
                    "temperature_2m": 16.4,
                    "apparent_temperature": 15.1,
                    "weather_code": 61,
                    "wind_gusts_10m": 22.0,
                    "precipitation": 0.6
                  },
                  "minutely_15": {
                    "time": ["2026-12-07T14:00", "2026-12-07T14:15"],
                    "precipitation": [0.6, 0.4]
                  },
                  "daily": {
                    "temperature_2m_max": [19.0, 20.5],
                    "temperature_2m_min": [11.0, 12.0],
                    "precipitation_probability_max": [70, 20],
                    "weather_code": [61, 2]
                  }
                }
                """.trimIndent()
            )
        )

        val base = server.url("").toString().trimEnd('/')
        val forecast = WeatherWorker.fetchForecast(HttpClient.okHttp, base, 30.04, 31.23)
        assertNotNull(forecast)
        assertEquals(16.4, forecast!!.current!!.temperature2m, 0.01)
        assertEquals(2, forecast.minutely15!!.precipitation.size)

        // HTTP 500 resilience
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal error"))
        assertNull(WeatherWorker.fetchForecast(HttpClient.okHttp, base, 30.04, 31.23))

        // Malformed JSON resilience
        server.enqueue(MockResponse().setBody("{broken_json"))
        assertNull(WeatherWorker.fetchAirQuality(HttpClient.okHttp, base, 30.04, 31.23))
    }

    @Test
    fun parsesEspnScoreboardAndFindsTeamMatch() {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "events": [
                    {
                      "id": "evt_999",
                      "date": "2026-12-07T18:00:00Z",
                      "competitions": [
                        {
                          "competitors": [
                            {"id": "364", "homeAway": "home", "score": "2", "team": {"id": "364", "displayName": "Liverpool", "shortDisplayName": "Liverpool", "abbreviation": "LIV"}},
                            {"id": "359", "homeAway": "away", "score": "1", "team": {"id": "359", "displayName": "Arsenal", "shortDisplayName": "Arsenal", "abbreviation": "ARS"}}
                          ],
                          "status": {
                            "displayClock": "67'",
                            "type": {"state": "in", "completed": false, "shortDetail": "67'"}
                          }
                        }
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val base = server.url("").toString().trimEnd('/')
        val board = EspnClient.fetchScoreboard("soccer", "eng.1", baseUrl = base)
        assertNotNull(board)
        val match = EspnClient.findTeamMatch(board!!, "364")
        assertNotNull(match)
        assertEquals("LIV", match!!.homeAbbr)
        assertEquals("2", match.homeScore)
        assertEquals("1", match.awayScore)
        assertEquals("in", match.state)
        assertEquals("67'", match.shortDetail)
    }

    @Test
    fun parsesYahooFinanceQuoteAndSearch() {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "chart": {
                    "result": [
                      {
                        "meta": {
                          "symbol": "AAPL",
                          "shortName": "Apple Inc.",
                          "currency": "USD",
                          "regularMarketPrice": 210.0,
                          "previousClose": 200.0
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "quotes": [
                    {"symbol": "NVDA", "shortname": "NVIDIA Corporation", "exchange": "NMS", "quoteType": "EQUITY"}
                  ]
                }
                """.trimIndent()
            )
        )

        val base = server.url("").toString().trimEnd('/')
        val quote = YahooFinanceClient.fetchQuote("AAPL", baseUrl = base)
        assertNotNull(quote)
        assertEquals("AAPL", quote!!.symbol)
        assertEquals(5.0, quote.changePercent, 0.01)

        val results = YahooFinanceClient.searchTickers("NVDA", baseUrl = base)
        assertEquals(1, results.size)
        assertTrue(results.first().symbol == "NVDA")
    }

    @Test
    fun parsesEspnGlobalSearchAndAllCompetitionsTeamNextEvent() {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "items": [
                    {"id": "359", "displayName": "Arsenal", "abbreviation": "ARS", "sport": "soccer", "league": "eng.1", "logos": [{"href": "https://a.espncdn.com/i/teamlogos/soccer/500/359.png"}]},
                    {"id": "13", "displayName": "Los Angeles Lakers", "abbreviation": "LAL", "sport": "basketball", "league": "nba"}
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "team": {
                    "id": "359",
                    "displayName": "Arsenal",
                    "nextEvent": [
                      {
                        "id": "401915367",
                        "date": "2026-12-09T20:00Z",
                        "league": {"name": "UEFA Champions League", "slug": "uefa.champions"},
                        "competitions": [
                          {
                            "competitors": [
                              {"id": "359", "homeAway": "home", "score": {"displayValue": "2"}, "team": {"id": "359", "shortDisplayName": "Arsenal", "abbreviation": "ARS", "logos": [{"href": "https://a.espncdn.com/i/teamlogos/soccer/500/359.png"}]}},
                              {"id": "86", "homeAway": "away", "score": {"displayValue": "0"}, "team": {"id": "86", "shortDisplayName": "Real Madrid", "abbreviation": "RMA", "logos": [{"href": "https://a.espncdn.com/i/teamlogos/soccer/500/86.png"}]}}
                            ],
                            "status": {"displayClock": "70'", "type": {"state": "in", "shortDetail": "70'"}}
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val base = server.url("").toString().trimEnd('/')
        val search = EspnClient.searchTeamsGlobal("Arsenal", searchBaseUrl = base)
        assertEquals(2, search.size)
        assertEquals("all", search[0].league) // Soccer normalized to all competitions!
        assertEquals("nba", search[1].league)

        val nextMatch = EspnClient.fetchSoccerTeamNextMatch("359", baseUrl = base)
        assertNotNull(nextMatch)
        assertEquals("UEFA Champions League", nextMatch!!.competitionName)
        assertEquals("ARS", nextMatch.homeAbbr)
        assertEquals("RMA", nextMatch.awayAbbr)
        assertEquals("2", nextMatch.homeScore)
        assertEquals("0", nextMatch.awayScore)
        assertEquals("https://a.espncdn.com/i/teamlogos/soccer/500/359.png", nextMatch.homeLogoUrl)
    }
}
