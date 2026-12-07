package com.liveglance.app.engine.finance

import com.liveglance.app.core.network.HttpClient
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

@Serializable
data class YahooChartResponse(
    val chart: YahooChartBody? = null
)

@Serializable
data class YahooChartBody(
    val result: List<YahooChartResult> = emptyList()
)

@Serializable
data class YahooChartResult(
    val meta: YahooChartMeta? = null
)

@Serializable
data class YahooChartMeta(
    val symbol: String = "",
    val shortName: String = "",
    val longName: String = "",
    val currency: String = "USD",
    val regularMarketPrice: Double = 0.0,
    val chartPreviousClose: Double = 0.0,
    val previousClose: Double = 0.0,
    val regularMarketDayHigh: Double = 0.0,
    val regularMarketDayLow: Double = 0.0
)

@Serializable
data class YahooSearchResponse(
    val quotes: List<YahooSearchQuote> = emptyList()
)

@Serializable
data class YahooSearchQuote(
    val symbol: String = "",
    val shortname: String = "",
    val longname: String = "",
    val exchange: String = "",
    val quoteType: String = ""
)

data class TickerQuote(
    val symbol: String,
    val displayName: String,
    val price: Double,
    val previousClose: Double,
    val changePercent: Double,
    val currency: String
)

object YahooFinanceClient {
    const val DEFAULT_BASE_URL = "https://query1.finance.yahoo.com"

    fun fetchQuote(
        symbol: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): TickerQuote? = runCatching {
        val encoded = URLEncoder.encode(symbol.trim().uppercase(), "UTF-8")
        val url = "$baseUrl/v8/finance/chart/$encoded?interval=1d&range=2d"
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val parsed = HttpClient.json.decodeFromString<YahooChartResponse>(resp.body.string())
            val meta = parsed.chart?.result?.firstOrNull()?.meta ?: return null
            val prev = when {
                meta.previousClose > 0.0 -> meta.previousClose
                meta.chartPreviousClose > 0.0 -> meta.chartPreviousClose
                else -> meta.regularMarketPrice
            }
            val pct = if (prev > 0.0) ((meta.regularMarketPrice - prev) / prev) * 100.0 else 0.0
            TickerQuote(
                symbol = meta.symbol.ifBlank { symbol.uppercase() },
                displayName = meta.shortName.ifBlank { meta.longName.ifBlank { symbol.uppercase() } },
                price = meta.regularMarketPrice,
                previousClose = prev,
                changePercent = pct,
                currency = meta.currency
            )
        }
    }.getOrNull()

    fun searchTickers(
        query: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): List<YahooSearchQuote> = runCatching {
        if (query.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$baseUrl/v1/finance/search?q=$encoded&quotesCount=10&newsCount=0"
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            HttpClient.json.decodeFromString<YahooSearchResponse>(resp.body.string())
                .quotes.filter { it.symbol.isNotBlank() }
        }
    }.getOrDefault(emptyList())
}
