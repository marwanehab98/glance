// WMO weather-code tables, AQI bands & meteorological thresholds are documented domain values.
@file:Suppress("MagicNumber")

package com.liveglance.app.engine.weather

import androidx.annotation.DrawableRes
import com.liveglance.app.R
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt

sealed class SmartWeatherDecision {
    data object None : SmartWeatherDecision()
    data class RainIncoming(
        val startsInMinutes: Int,
        val durationMinutes: Int,
        val currentTemp: Int,
        val unit: String,
        val weatherCode: Int = 61
    ) : SmartWeatherDecision()
    data class RainActive(
        val endsInMinutes: Int,
        val progressPercent: Int,
        val currentTemp: Int,
        val unit: String,
        val weatherCode: Int = 61
    ) : SmartWeatherDecision()
    data class DailyBrief(
        val headline: String,
        val isEveningTomorrow: Boolean,
        val currentOrHigh: Int,
        val feelsOrLow: Int,
        val precipProb: Int,
        val unit: String,
        val dateKey: String,
        val weatherCode: Int = 0,
        val isDay: Boolean = true
    ) : SmartWeatherDecision()
}

data class AirQualityDecision(
    val shouldAlert: Boolean,
    val usAqi: Int,
    val pm25: Int,
    val pm10: Int,
    val severityLabel: String
)

data class SevereWeatherDecision(
    val title: String,
    val chipLabel: String,
    val description: String,
    val dedupKey: String
)

object WeatherIconMapper {
    /**
     * Maps Open-Meteo WMO weather interpretation codes + day/night flag to a crisp monochrome Live Update icon.
     */
    @DrawableRes
    fun iconFor(weatherCode: Int, isDay: Boolean = true): Int = when (weatherCode) {
        0 -> if (isDay) R.drawable.ic_notif_weather_sunny else R.drawable.ic_notif_weather_night
        1, 2 -> if (isDay) R.drawable.ic_notif_weather_partly_cloudy else R.drawable.ic_notif_weather_night
        3 -> R.drawable.ic_notif_weather
        45, 48 -> R.drawable.ic_notif_weather_fog
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> R.drawable.ic_notif_weather_rain
        71, 73, 75, 77, 85, 86 -> R.drawable.ic_notif_weather_snow
        95, 96, 99 -> R.drawable.ic_notif_weather_storm
        else -> R.drawable.ic_notif_weather
    }

    @DrawableRes
    fun iconForPrecipitation(weatherCode: Int): Int = when (weatherCode) {
        95, 96, 99 -> R.drawable.ic_notif_weather_storm
        71, 73, 75, 77, 85, 86 -> R.drawable.ic_notif_weather_snow
        else -> R.drawable.ic_notif_weather_rain
    }

    @DrawableRes
    fun iconForSevereAlert(title: String, weatherCode: Int): Int {
        val lower = title.lowercase(Locale.ROOT)
        return when {
            lower.contains("thunder") || lower.contains("lightning") || weatherCode in setOf(95, 96, 99) ->
                R.drawable.ic_notif_weather_storm
            lower.contains("snow") || lower.contains("blizzard") || lower.contains("freeze") || weatherCode in setOf(71, 73, 75, 77, 85, 86) ->
                R.drawable.ic_notif_weather_snow
            lower.contains("rain") || lower.contains("flood") ->
                R.drawable.ic_notif_weather_rain
            else -> R.drawable.ic_notif_alert
        }
    }
}

object WeatherEvaluator {
    private const val AQI_HYSTERESIS = 15

    fun formatTemp(celsius: Double, useFahrenheit: Boolean): Int =
        if (useFahrenheit) ((celsius * 9.0 / 5.0) + 32.0).roundToInt() else celsius.roundToInt()

    @Suppress("ComplexCondition", "CyclomaticComplexMethod", "LongMethod", "ReturnCount")
    fun evaluateSmartWeather(
        forecast: OpenMeteoForecastResponse,
        useFahrenheit: Boolean,
        localHour: Int,
        dateKey: String,
        nowLocalDateTime: LocalDateTime = LocalDateTime.now()
    ): SmartWeatherDecision {
        val current = forecast.current ?: return SmartWeatherDecision.None
        val unit = if (useFahrenheit) "°F" else "°C"
        val curTemp = formatTemp(current.temperature2m, useFahrenheit)
        val feelsTemp = formatTemp(current.apparentTemperature, useFahrenheit)

        // 1. Check 15-min precipitation forecast aligned to current local time
        val times = forecast.minutely15?.time.orEmpty()
        val startIdx = if (times.isNotEmpty()) {
            val cutoff = nowLocalDateTime.minusMinutes(14)
            times.indexOfFirst { ts ->
                runCatching { !LocalDateTime.parse(ts).isBefore(cutoff) }.getOrDefault(false)
            }.takeIf { it >= 0 } ?: 0
        } else {
            0
        }
        val precipSlots = forecast.minutely15?.precipitation?.drop(startIdx)?.take(8).orEmpty()
        val wetThresholdMm = 0.2
        if (precipSlots.isNotEmpty()) {
            val currentlyRaining = current.precipitation >= wetThresholdMm || precipSlots.first() >= wetThresholdMm
            if (currentlyRaining) {
                val dryIndex = precipSlots.indexOfFirst { it < wetThresholdMm }
                val remainingSlots = if (dryIndex > 0) dryIndex else precipSlots.size
                val endsInMin = (remainingSlots * 15).coerceAtLeast(15)
                val progress = (((precipSlots.size - remainingSlots).coerceAtLeast(1) * 100) / precipSlots.size)
                    .coerceIn(15, 90)
                return SmartWeatherDecision.RainActive(
                    endsInMinutes = endsInMin,
                    progressPercent = progress,
                    currentTemp = curTemp,
                    unit = unit,
                    weatherCode = current.weatherCode
                )
            } else {
                val nextWetIdx = precipSlots.take(4).indexOfFirst { it >= wetThresholdMm }
                if (nextWetIdx in 1..3) {
                    val startsIn = nextWetIdx * 15
                    val durationSlots = precipSlots.drop(nextWetIdx).takeWhile { it >= wetThresholdMm }.size.coerceAtLeast(1)
                    return SmartWeatherDecision.RainIncoming(
                        startsInMinutes = startsIn,
                        durationMinutes = durationSlots * 15,
                        currentTemp = curTemp,
                        unit = unit,
                        weatherCode = current.weatherCode
                    )
                }
            }
        }

        // 2. Smart morning brief (7–9 AM) or evening tomorrow forecast (8–10 PM)
        val daily = forecast.daily
        if (localHour in 7..9 && daily != null && daily.tempMax.isNotEmpty()) {
            val prob = daily.precipProbMax.firstOrNull() ?: 0
            return SmartWeatherDecision.DailyBrief(
                headline = "Today's weather",
                isEveningTomorrow = false,
                currentOrHigh = curTemp,
                feelsOrLow = feelsTemp,
                precipProb = prob,
                unit = unit,
                dateKey = "morning_$dateKey",
                weatherCode = current.weatherCode,
                isDay = current.isDay == 1
            )
        }
        if (localHour in 20..22 && daily != null && daily.tempMax.size >= 2 && daily.tempMin.size >= 2) {
            val tomHigh = formatTemp(daily.tempMax[1], useFahrenheit)
            val tomLow = formatTemp(daily.tempMin[1], useFahrenheit)
            val tomProb = daily.precipProbMax.getOrNull(1) ?: 0
            val tomCode = daily.weatherCode.getOrNull(1) ?: current.weatherCode
            return SmartWeatherDecision.DailyBrief(
                headline = "Tomorrow's forecast",
                isEveningTomorrow = true,
                currentOrHigh = tomHigh,
                feelsOrLow = tomLow,
                precipProb = tomProb,
                unit = unit,
                dateKey = "evening_$dateKey",
                weatherCode = tomCode,
                isDay = true
            )
        }

        return SmartWeatherDecision.None
    }

    fun evaluateAirQuality(
        aq: OpenMeteoAirQualityResponse,
        threshold: Int,
        currentlyAlerting: Boolean
    ): AirQualityDecision {
        val cur = aq.current ?: return AirQualityDecision(false, 0, 0, 0, "Good")
        val effectiveThreshold = if (currentlyAlerting) {
            (threshold - AQI_HYSTERESIS).coerceAtLeast(50)
        } else {
            threshold
        }
        val shouldAlert = cur.usAqi >= effectiveThreshold
        val severity = when {
            cur.usAqi >= 300 -> "Hazardous"
            cur.usAqi >= 200 -> "Very Poor"
            cur.usAqi >= 150 -> "Unhealthy"
            cur.usAqi >= 100 -> "Sensitive"
            else -> "Moderate"
        }
        return AirQualityDecision(
            shouldAlert = shouldAlert,
            usAqi = cur.usAqi,
            pm25 = cur.pm25.roundToInt(),
            pm10 = cur.pm10.roundToInt(),
            severityLabel = severity
        )
    }

    @Suppress("CyclomaticComplexMethod")
    fun evaluateSevereWeather(
        forecast: OpenMeteoForecastResponse,
        officialAlerts: List<WeatherApiAlertItem> = emptyList(),
        useFahrenheit: Boolean = false
    ): SevereWeatherDecision? {
        // Prefer official CAP government warning if available
        officialAlerts.firstOrNull { it.headline.isNotBlank() || it.event.isNotBlank() }?.let { alert ->
            val event = alert.event.ifBlank { alert.headline }.take(40)
            val chip = when {
                event.contains("dust", true) || event.contains("sand", true) -> "Dust"
                event.contains("flood", true) -> "Flood"
                event.contains("heat", true) -> "Heat"
                event.contains("wind", true) -> "Wind"
                event.contains("storm", true) || event.contains("thunder", true) -> "Storm"
                else -> "Alert"
            }
            return SevereWeatherDecision(
                title = alert.headline.ifBlank { event },
                chipLabel = chip,
                description = alert.desc.ifBlank { alert.severity.ifBlank { "Official weather advisory in effect." } }.take(240),
                dedupKey = "cap_${event.hashCode()}"
            )
        }

        // Keyless Open-Meteo WMO & extreme threshold fallback
        val cur = forecast.current ?: return null
        return when {
            cur.weatherCode in 95..99 -> SevereWeatherDecision(
                title = "Thunderstorm warning",
                chipLabel = "Storm",
                description = "Active thunderstorm conditions detected nearby. Seek shelter if outdoors.",
                dedupKey = "wmo_storm_${cur.weatherCode}"
            )
            cur.temperature2m >= 40.0 -> {
                val disp = formatTemp(cur.temperature2m, useFahrenheit)
                val unit = if (useFahrenheit) "°F" else "°C"
                SevereWeatherDecision(
                    title = "Extreme heat · $disp$unit",
                    chipLabel = "Heat",
                    description = "Dangerous heat detected ($disp$unit). Stay hydrated and limit direct sun exposure.",
                    dedupKey = "extreme_heat_${disp / 2}"
                )
            }
            cur.windGusts10m >= 60.0 -> SevereWeatherDecision(
                title = "High wind advisory · ${cur.windGusts10m.roundToInt()} km/h",
                chipLabel = "Wind",
                description = "Strong wind gusts of ${cur.windGusts10m.roundToInt()} km/h detected in your area.",
                dedupKey = "high_wind_${(cur.windGusts10m / 10).toInt()}"
            )
            else -> null
        }
    }
}
