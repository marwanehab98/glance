package com.liveglance.app.engine.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class OpenMeteoForecastResponse(
    val current: CurrentWeather? = null,
    @SerialName("minutely_15") val minutely15: Minutely15Data? = null,
    val daily: DailyWeather? = null
)

@Serializable
data class CurrentWeather(
    @SerialName("temperature_2m") val temperature2m: Double = 0.0,
    @SerialName("apparent_temperature") val apparentTemperature: Double = 0.0,
    @SerialName("weather_code") val weatherCode: Int = 0,
    @SerialName("is_day") val isDay: Int = 1,
    @SerialName("wind_gusts_10m") val windGusts10m: Double = 0.0,
    val precipitation: Double = 0.0
)

@Serializable
data class Minutely15Data(
    val time: List<String> = emptyList(),
    val precipitation: List<Double> = emptyList()
)

@Serializable
data class DailyWeather(
    val time: List<String> = emptyList(),
    @SerialName("temperature_2m_max") val tempMax: List<Double> = emptyList(),
    @SerialName("temperature_2m_min") val tempMin: List<Double> = emptyList(),
    @SerialName("precipitation_probability_max") val precipProbMax: List<Int> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int> = emptyList()
)

@Serializable
data class OpenMeteoAirQualityResponse(
    val current: CurrentAirQuality? = null
)

@Serializable
data class CurrentAirQuality(
    @SerialName("us_aqi") val usAqi: Int = 0,
    @SerialName("european_aqi") val europeanAqi: Int = 0,
    @SerialName("pm2_5") val pm25: Double = 0.0,
    val pm10: Double = 0.0,
    val dust: Double = 0.0
)

@Serializable
data class WeatherApiAlertsResponse(
    val alerts: WeatherApiAlertContainer? = null
)

@Serializable
data class WeatherApiAlertContainer(
    val alert: List<WeatherApiAlertItem> = emptyList()
)

@Serializable
data class WeatherApiAlertItem(
    val headline: String = "",
    val severity: String = "",
    val event: String = "",
    val desc: String = "",
    val expires: String = ""
)
