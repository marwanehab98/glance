package com.liveglance.app.engine.finance

import com.liveglance.app.core.util.logOnFailure
import com.liveglance.app.core.util.GlanceLog
import androidx.compose.runtime.Immutable
import com.liveglance.app.core.network.ApiResult
import com.liveglance.app.core.network.HttpClient
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale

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

@Immutable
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
    private const val TAG = "YahooFinanceClient"
    const val DEFAULT_BASE_URL = "https://query1.finance.yahoo.com"

    fun fetchQuote(
        symbol: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): TickerQuote? = runCatching {
        val encoded = URLEncoder.encode(symbol.trim().uppercase(Locale.ROOT), "UTF-8")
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
                symbol = meta.symbol.ifBlank { symbol.uppercase(Locale.ROOT) },
                displayName = meta.shortName.ifBlank { meta.longName.ifBlank { symbol.uppercase(Locale.ROOT) } },
                price = meta.regularMarketPrice,
                previousClose = prev,
                changePercent = pct,
                currency = meta.currency
            )
        }
    }.logOnFailure(TAG, "fetchQuote($symbol) failed").getOrNull()

    fun searchTickers(
        query: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): List<YahooSearchQuote> = when (val res = searchTickersResult(query, client, baseUrl)) {
        is ApiResult.Success -> res.data
        else -> emptyList()
    }

    @Suppress("TooGenericExceptionCaught")
    fun searchTickersResult(
        query: String,
        client: OkHttpClient = HttpClient.okHttp,
        baseUrl: String = DEFAULT_BASE_URL
    ): ApiResult<List<YahooSearchQuote>> = try {
        if (query.isBlank()) {
            ApiResult.Success(emptyList())
        } else {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "$baseUrl/v1/finance/search?q=$encoded&quotesCount=10&newsCount=0"
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    ApiResult.HttpError(resp.code, "Finance search failed (HTTP ${resp.code})")
                } else {
                    val quotes = HttpClient.json.decodeFromString<YahooSearchResponse>(resp.body.string())
                        .quotes
                        .filter { it.symbol.isNotBlank() }
                        .distinctBy { it.symbol }
                    ApiResult.Success(quotes)
                }
            }
        }
    } catch (e: Exception) {
        GlanceLog.w(TAG, "searchTickers failed: ${e.message}")
        ApiResult.NetworkError(e.message ?: "Network error searching tickers")
    }
}
