package com.liveglance.app.engine.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.android.gms.location.LocationServices
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.LiveUpdateValidator
import com.liveglance.app.core.liveupdate.ProgressSegmentSpec
import com.liveglance.app.core.network.HttpClient
import com.liveglance.app.core.util.GlanceLog
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class WeatherWorker@JvmOverloads constructor(
    appContext: Context,
    params: WorkerParameters,
    private val container: AppContainer = LiveGlanceApp.container(appContext)
) : CoroutineWorker(appContext, params) {

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    override suspend fun doWork(): Result = withContext(container.dispatchers.io) {
        val prefsStore = container.preferencesStore
        val settings = prefsStore.currentSettings()
        val anyEnvEnabled = settings.isEnabled(FeatureModule.WEATHER) ||
            settings.isEnabled(FeatureModule.AIR_QUALITY) ||
            settings.isEnabled(FeatureModule.SEVERE_ALERTS)
        if (!anyEnvEnabled) return@withContext Result.success()

        val coords = resolveCoordinates(prefsStore, settings.lastLat, settings.lastLon)
            ?: return@withContext Result.success()

        val baseForecastUrl = inputData.getString(KEY_FORECAST_BASE_URL)
            ?: "https://api.open-meteo.com"
        val baseAqiUrl = inputData.getString(KEY_AQI_BASE_URL)
            ?: "https://air-quality-api.open-meteo.com"
        val baseWeatherApiUrl = inputData.getString(KEY_WEATHERAPI_BASE_URL)
            ?: "https://api.weatherapi.com"

        val publisher = container.publisher

        val weatherOrSevereEnabled = settings.isEnabled(FeatureModule.WEATHER) ||
            settings.isEnabled(FeatureModule.SEVERE_ALERTS)
        val aqiEnabled = settings.isEnabled(FeatureModule.AIR_QUALITY)

        var anyNetworkAttempted = false
        var anyNetworkSucceeded = false

        if (weatherOrSevereEnabled) {
            anyNetworkAttempted = true
            val forecast = fetchForecast(HttpClient.okHttp, baseForecastUrl, coords.first, coords.second)
            if (forecast != null) {
                anyNetworkSucceeded = true
                if (settings.isEnabled(FeatureModule.WEATHER)) {
                    handleSmartWeather(publisher, forecast, settings.useFahrenheit)
                }
                if (settings.isEnabled(FeatureModule.SEVERE_ALERTS)) {
                    val officialAlerts = if (settings.weatherApiKey.isNotBlank()) {
                        fetchWeatherApiAlerts(
                            HttpClient.okHttp,
                            baseWeatherApiUrl,
                            settings.weatherApiKey,
                            coords.first,
                            coords.second
                        )
                    } else {
                        emptyList()
                    }
                    handleSevereAlerts(publisher, forecast, officialAlerts, settings.useFahrenheit)
                }
            }
        }

        if (aqiEnabled) {
            anyNetworkAttempted = true
            val aq = fetchAirQuality(HttpClient.okHttp, baseAqiUrl, coords.first, coords.second)
            if (aq != null) {
                anyNetworkSucceeded = true
                val decision = WeatherEvaluator.evaluateAirQuality(
                    aq = aq,
                    threshold = settings.aqiThreshold,
                    currentlyAlerting = settings.isAqiAlerting
                )
                if (decision.shouldAlert) {
                    val publishResult = publisher.publish(
                        LiveUpdateRequest(
                            module = FeatureModule.AIR_QUALITY,
                            dedupKey = "aqi_${LocalDate.now()}_${decision.usAqi / 25}",
                            title = "Air quality · ${decision.severityLabel}",
                            shortChipText = "AQI ${decision.usAqi}".take(LiveUpdateValidator.MAX_CHIP_CHARS),
                            template = LiveUpdateTemplate.Metric(
                                metrics = listOf(
                                    LiveMetricItem("US AQI", LiveMetricValue.IntVal(decision.usAqi)),
                                    LiveMetricItem("PM2.5", LiveMetricValue.IntVal(decision.pm25, "µg")),
                                    LiveMetricItem("PM10", LiveMetricValue.IntVal(decision.pm10, "µg"))
                                ),
                                criticalIndex = 0
                            )
                        )
                    )
                    if (publishResult.posted || settings.isAqiAlerting) {
                        prefsStore.setAqiAlerting(true)
                    }
                } else {
                    publisher.cancelModule(FeatureModule.AIR_QUALITY)
                    if (settings.isAqiAlerting) {
                        prefsStore.setAqiAlerting(false)
                    }
                }
            }
        }

        if (anyNetworkAttempted && !anyNetworkSucceeded) {
            return@withContext if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }

        Result.success()
    }

    @Suppress("LongMethod")
    private suspend fun handleSmartWeather(
        publisher: LiveUpdatePublisher,
        forecast: OpenMeteoForecastResponse,
        useFahrenheit: Boolean
    ) {
        val nowLocalDateTime = LocalDateTime.now()
        val nowHour = inputData.getInt(KEY_OVERRIDE_HOUR, nowLocalDateTime.hour)
        val dateKey = nowLocalDateTime.toLocalDate().toString()
        val rainBucket = nowHour / 2
        when (val decision = WeatherEvaluator.evaluateSmartWeather(forecast, useFahrenheit, nowHour, dateKey, nowLocalDateTime)) {
            is SmartWeatherDecision.None -> {
                publisher.cancelModule(FeatureModule.WEATHER)
            }
            is SmartWeatherDecision.RainIncoming -> {
                val targetMs = container.clock.millis() + decision.startsInMinutes * 60_000L
                publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.WEATHER,
                        dedupKey = "rain_in_${dateKey}_$rainBucket",
                        title = "Rain starting in ${decision.startsInMinutes} min",
                        shortChipText = "${decision.startsInMinutes}m",
                        whenEpochMs = targetMs,
                        smallIconRes = WeatherIconMapper.iconForPrecipitation(decision.weatherCode),
                        template = LiveUpdateTemplate.Metric(
                            metrics = listOf(
                                LiveMetricItem("Starts", LiveMetricValue.CountdownVal(targetMs)),
                                LiveMetricItem("Lasts", LiveMetricValue.IntVal(decision.durationMinutes, "m")),
                                LiveMetricItem("Temp", LiveMetricValue.IntVal(decision.currentTemp, decision.unit))
                            ),
                            criticalIndex = 0
                        )
                    )
                )
            }
            is SmartWeatherDecision.RainActive -> {
                publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.WEATHER,
                        dedupKey = "rain_active_${dateKey}_$rainBucket",
                        title = "Rain ending in ~${decision.endsInMinutes} min",
                        shortChipText = "${decision.currentTemp}${decision.unit}",
                        smallIconRes = WeatherIconMapper.iconForPrecipitation(decision.weatherCode),
                        template = LiveUpdateTemplate.Progress(
                            body = "Currently ${decision.currentTemp}${decision.unit} · Rain expected to clear in ${decision.endsInMinutes} min",
                            progress = decision.progressPercent,
                            segments = listOf(
                                ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFF2979FF.toInt()),
                                ProgressSegmentSpec(LiveUpdateValidator.PROGRESS_HALF, 0xFF64B5F6.toInt())
                            )
                        )
                    )
                )
            }
            is SmartWeatherDecision.DailyBrief -> {
                val metrics = if (decision.isEveningTomorrow) {
                    listOf(
                        LiveMetricItem("High", LiveMetricValue.IntVal(decision.currentOrHigh, decision.unit)),
                        LiveMetricItem("Low", LiveMetricValue.IntVal(decision.feelsOrLow, decision.unit)),
                        LiveMetricItem("Rain", LiveMetricValue.IntVal(decision.precipProb, "%"))
                    )
                } else {
                    listOf(
                        LiveMetricItem("Now", LiveMetricValue.IntVal(decision.currentOrHigh, decision.unit)),
                        LiveMetricItem("Feels", LiveMetricValue.IntVal(decision.feelsOrLow, decision.unit)),
                        LiveMetricItem("Rain", LiveMetricValue.IntVal(decision.precipProb, "%"))
                    )
                }
                publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.WEATHER,
                        dedupKey = decision.dateKey,
                        title = decision.headline,
                        shortChipText = "${decision.currentOrHigh}${decision.unit}",
                        smallIconRes = WeatherIconMapper.iconFor(decision.weatherCode, decision.isDay),
                        template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                        dismissCooldownMs = 8 * 60 * 60 * 1000L
                    )
                )
            }
        }
    }

    private suspend fun handleSevereAlerts(
        publisher: LiveUpdatePublisher,
        forecast: OpenMeteoForecastResponse,
        officialAlerts: List<WeatherApiAlertItem>,
        useFahrenheit: Boolean
    ) {
        val alert = WeatherEvaluator.evaluateSevereWeather(forecast, officialAlerts, useFahrenheit)
        if (alert != null) {
            val code = forecast.current?.weatherCode ?: 0
            publisher.publish(
                LiveUpdateRequest(
                    module = FeatureModule.SEVERE_ALERTS,
                    dedupKey = alert.dedupKey,
                    title = alert.title,
                    shortChipText = alert.chipLabel,
                    smallIconRes = WeatherIconMapper.iconForSevereAlert(alert.title, code),
                    template = LiveUpdateTemplate.BigText(
                        summary = alert.description.take(MAX_ALERT_SUMMARY_CHARS),
                        expandedText = alert.description
                    ),
                    dismissCooldownMs = 4 * 60 * 60 * 1000L
                )
            )
        } else {
            // Cancel only the local worker slot so mirrored Pixel Weather alerts remain intact
            publisher.cancel(FeatureModule.SEVERE_ALERTS.baseNotificationId)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("TooGenericExceptionCaught")
    private suspend fun resolveCoordinates(
        prefsStore: PreferencesStore,
        savedLat: Double?,
        savedLon: Double?
    ): Pair<Double, Double>? {
        val hasPerm = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPerm) {
            val fresh = try {
                withTimeoutOrNull(10_000L) {
                    val client = LocationServices.getFusedLocationProviderClient(applicationContext)
                    suspendCancellableCoroutine<Pair<Double, Double>?> { cont ->
                        client.lastLocation
                            .addOnSuccessListener { loc ->
                                if (cont.isActive) cont.resume(loc?.let { it.latitude to it.longitude })
                            }
                            .addOnFailureListener {
                                if (cont.isActive) cont.resume(null)
                            }
                            .addOnCanceledListener {
                                if (cont.isActive) cont.resume(null)
                            }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                GlanceLog.w(TAG, "Location lookup failed", e)
                null
            }

            if (fresh != null) {
                prefsStore.saveLastLocation(fresh.first, fresh.second)
                return fresh
            }
        }
        return if (savedLat != null && savedLon != null) savedLat to savedLon else null
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 3
        private const val MAX_ALERT_SUMMARY_CHARS = 90
        private const val TAG = "WeatherWorker"
        const val KEY_FORECAST_BASE_URL = "forecast_base_url"
        const val KEY_AQI_BASE_URL = "aqi_base_url"
        const val KEY_WEATHERAPI_BASE_URL = "weatherapi_base_url"
        const val KEY_OVERRIDE_HOUR = "override_hour"

        fun fetchForecast(
            client: OkHttpClient,
            baseUrl: String,
            lat: Double,
            lon: Double
        ): OpenMeteoForecastResponse? = runCatching {
            val url = "$baseUrl/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,apparent_temperature,weather_code,is_day,wind_gusts_10m,precipitation" +
                "&minutely_15=precipitation&forecast_minutely_15=8" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code" +
                "&timezone=auto&forecast_days=2"
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body.string()
                HttpClient.json.decodeFromString<OpenMeteoForecastResponse>(body)
            }
        }.onFailure { logFailure("fetchForecast", it) }.getOrNull()

        fun fetchAirQuality(
            client: OkHttpClient,
            baseUrl: String,
            lat: Double,
            lon: Double
        ): OpenMeteoAirQualityResponse? = runCatching {
            val url = "$baseUrl/v1/air-quality?latitude=$lat&longitude=$lon&current=us_aqi,european_aqi,pm2_5,pm10,dust"
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body.string()
                HttpClient.json.decodeFromString<OpenMeteoAirQualityResponse>(body)
            }
        }.onFailure { logFailure("fetchAirQuality", it) }.getOrNull()

        fun fetchWeatherApiAlerts(
            client: OkHttpClient,
            baseUrl: String,
            apiKey: String,
            lat: Double,
            lon: Double
        ): List<WeatherApiAlertItem> = runCatching {
            val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
                ?.addPathSegments("v1/forecast.json")
                ?.addQueryParameter("key", apiKey)
                ?.addQueryParameter("q", "$lat,$lon")
                ?.addQueryParameter("days", "1")
                ?.addQueryParameter("alerts", "yes")
                ?.addQueryParameter("aqi", "no")
                ?.build()
                ?: return emptyList()
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body.string()
                HttpClient.json.decodeFromString<WeatherApiAlertsResponse>(body).alerts?.alert.orEmpty()
            }
        }.onFailure { logFailure("fetchSevereAlerts", it) }.getOrDefault(emptyList())

        private fun logFailure(op: String, error: Throwable) {
            if (error is CancellationException) throw error
            GlanceLog.w(TAG, "$op failed", error)
        }
    }
}
