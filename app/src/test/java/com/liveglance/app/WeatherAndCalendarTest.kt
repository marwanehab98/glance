package com.liveglance.app

import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import com.liveglance.app.core.liveupdate.LiveUpdateValidator
import com.liveglance.app.engine.calendar.CalendarEngine
import com.liveglance.app.engine.weather.CurrentAirQuality
import com.liveglance.app.engine.weather.CurrentWeather
import com.liveglance.app.engine.weather.DailyWeather
import com.liveglance.app.engine.weather.Minutely15Data
import com.liveglance.app.engine.weather.OpenMeteoAirQualityResponse
import com.liveglance.app.engine.weather.OpenMeteoForecastResponse
import com.liveglance.app.engine.weather.SmartWeatherDecision
import com.liveglance.app.engine.weather.WeatherApiAlertItem
import com.liveglance.app.engine.weather.WeatherEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherAndCalendarTest {

    @Test
    fun smartWeatherDetectsIncomingRainAndActiveRain() {
        val incomingForecast = OpenMeteoForecastResponse(
            current = CurrentWeather(temperature2m = 18.0, apparentTemperature = 17.0, precipitation = 0.0),
            minutely15 = Minutely15Data(precipitation = listOf(0.0, 0.0, 1.4, 2.0, 0.8, 0.0))
        )
        val decision = WeatherEvaluator.evaluateSmartWeather(incomingForecast, useFahrenheit = false, localHour = 14, dateKey = "2026-12-07")
        assertTrue(decision is SmartWeatherDecision.RainIncoming)
        val rainIn = decision as SmartWeatherDecision.RainIncoming
        assertEquals(30, rainIn.startsInMinutes)
        assertEquals(45, rainIn.durationMinutes)

        val activeForecast = OpenMeteoForecastResponse(
            current = CurrentWeather(temperature2m = 16.0, precipitation = 1.2),
            minutely15 = Minutely15Data(precipitation = listOf(1.2, 0.9, 0.0, 0.0))
        )
        val activeDecision = WeatherEvaluator.evaluateSmartWeather(activeForecast, useFahrenheit = false, localHour = 14, dateKey = "2026-12-07")
        assertTrue(activeDecision is SmartWeatherDecision.RainActive)
    }

    @Test
    fun smartWeatherStaysQuietMiddayWhenDry() {
        val dry = OpenMeteoForecastResponse(
            current = CurrentWeather(temperature2m = 22.0, apparentTemperature = 22.0, precipitation = 0.0),
            minutely15 = Minutely15Data(precipitation = listOf(0.0, 0.0, 0.0, 0.0)),
            daily = DailyWeather(tempMax = listOf(24.0, 23.0), tempMin = listOf(14.0, 13.0), precipProbMax = listOf(5, 10))
        )
        assertEquals(
            SmartWeatherDecision.None,
            WeatherEvaluator.evaluateSmartWeather(dry, useFahrenheit = false, localHour = 13, dateKey = "2026-12-07")
        )
        val morning = WeatherEvaluator.evaluateSmartWeather(dry, useFahrenheit = false, localHour = 8, dateKey = "2026-12-07")
        assertTrue(morning is SmartWeatherDecision.DailyBrief && !morning.isEveningTomorrow)
        val evening = WeatherEvaluator.evaluateSmartWeather(dry, useFahrenheit = true, localHour = 21, dateKey = "2026-12-07")
        assertTrue(evening is SmartWeatherDecision.DailyBrief && evening.isEveningTomorrow && evening.unit == "°F")
    }

    @Test
    fun aqiHysteresisPreventsFlickering() {
        val aq = OpenMeteoAirQualityResponse(CurrentAirQuality(usAqi = 92, pm25 = 35.0, pm10 = 60.0))
        assertFalse(WeatherEvaluator.evaluateAirQuality(aq, threshold = 100, currentlyAlerting = false).shouldAlert)
        assertTrue(WeatherEvaluator.evaluateAirQuality(aq, threshold = 100, currentlyAlerting = true).shouldAlert)

        val recovered = OpenMeteoAirQualityResponse(CurrentAirQuality(usAqi = 80))
        assertFalse(WeatherEvaluator.evaluateAirQuality(recovered, threshold = 100, currentlyAlerting = true).shouldAlert)
    }

    @Test
    fun severeWeatherPrefersCapAlertAndFallsBackToWmo() {
        val calm = OpenMeteoForecastResponse(CurrentWeather(temperature2m = 22.0, weatherCode = 1))
        assertNull(WeatherEvaluator.evaluateSevereWeather(calm))

        val cap = WeatherEvaluator.evaluateSevereWeather(
            calm,
            officialAlerts = listOf(WeatherApiAlertItem(headline = "Sandstorm Warning", event = "Dust Storm", desc = "Low visibility"))
        )
        assertEquals("Dust", cap?.chipLabel)

        val storm = OpenMeteoForecastResponse(CurrentWeather(temperature2m = 20.0, weatherCode = 95))
        assertEquals("Storm", WeatherEvaluator.evaluateSevereWeather(storm)?.chipLabel)

        val heat = OpenMeteoForecastResponse(CurrentWeather(temperature2m = 42.5, weatherCode = 0))
        assertEquals("Heat", WeatherEvaluator.evaluateSevereWeather(heat)?.chipLabel)
    }

    @Test
    fun calendarExtractsMeetingLinksAndFlights() {
        val url = CalendarEngine.extractMeetingUrl("", "Join us at https://meet.google.com/abc-defg-hij.")
        assertEquals("https://meet.google.com/abc-defg-hij", url)

        val flight = CalendarEngine.detectFlightFromEvent("Flight MS 777 to London", "CAI -> LHR", "EgyptAir booking")
        assertNotNull(flight)
        assertEquals("MS777", flight!!.flightNumber)
        assertEquals("CAI", flight.origin)
        assertEquals("LHR", flight.destination)

        assertNull(CalendarEngine.detectFlightFromEvent("Dentist appointment", "Downtown", "Room MS 102"))
    }

    @Test
    fun validatorEnforcesChipAndMetricLimits() {
        assertEquals("1234567", LiveUpdateValidator.sanitizeChipText("1234567890"))
        assertEquals("1234567890", LiveUpdateValidator.sanitizeMetricLabel("123456789012345"))

        val invalid = LiveUpdateRequest(
            module = FeatureModule.WEATHER,
            title = "",
            template = LiveUpdateTemplate.Metric(emptyList(), criticalIndex = 0)
        )
        assertTrue(LiveUpdateValidator.validate(invalid).size >= 2)

        val valid = LiveUpdateRequest(
            module = FeatureModule.WEATHER,
            title = "Weather",
            template = LiveUpdateTemplate.Metric(listOf(LiveMetricItem("Temp", LiveMetricValue.IntVal(16, "°C"))))
        )
        assertTrue(LiveUpdateValidator.validate(valid).isEmpty())
    }

    @Test
    fun weatherIconMapperCoversAllConditionsAndDayNight() {
        assertEquals(R.drawable.ic_notif_weather_sunny, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(0, isDay = true))
        assertEquals(R.drawable.ic_notif_weather_night, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(0, isDay = false))
        assertEquals(R.drawable.ic_notif_weather_partly_cloudy, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(2, isDay = true))
        assertEquals(R.drawable.ic_notif_weather, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(3, isDay = true))
        assertEquals(R.drawable.ic_notif_weather_fog, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(45, isDay = true))
        assertEquals(R.drawable.ic_notif_weather_rain, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(61, isDay = true))
        assertEquals(R.drawable.ic_notif_weather_snow, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(73, isDay = true))
        assertEquals(R.drawable.ic_notif_weather_storm, com.liveglance.app.engine.weather.WeatherIconMapper.iconFor(95, isDay = true))
        assertEquals(R.drawable.ic_notif_weather_storm, com.liveglance.app.engine.weather.WeatherIconMapper.iconForSevereAlert("Thunderstorm Warning", 95))
    }

    @Test
    fun calendarRemindersTriggerDayBeforeTwoHoursBeforeAndAllDayBirthdays() {
        val zone = java.time.ZoneId.of("Africa/Cairo")
        val dec8NineAm = java.time.ZonedDateTime.of(2026, 12, 8, 9, 10, 0, 0, zone).toInstant().toEpochMilli()
        val dec9NineAm = java.time.ZonedDateTime.of(2026, 12, 9, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dec9TenAm = java.time.ZonedDateTime.of(2026, 12, 9, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        // 1. Timed event tomorrow at 9:00 AM with a 1-day (1440m) reminder -> fires at Dec 8 9:00 AM
        val doctorTomorrow = com.liveglance.app.engine.calendar.CalendarEventItem(
            eventId = 10L,
            title = "Dentist appointment",
            beginMs = dec9NineAm,
            endMs = dec9TenAm,
            location = "Maadi Clinic",
            description = "",
            allDay = false,
            reminderMinutes = listOf(1440, 30)
        )
        val evalDayBefore = CalendarEngine.evaluateEvents(
            events = listOf(doctorTomorrow),
            defaultLeadMinutes = 30,
            nowMs = dec8NineAm,
            zone = zone
        )
        assertTrue(evalDayBefore.activeDecision is com.liveglance.app.engine.calendar.CalendarAlertDecision.CustomReminder)
        val rem = evalDayBefore.activeDecision as com.liveglance.app.engine.calendar.CalendarAlertDecision.CustomReminder
        assertEquals(1440, rem.reminderMinutes)
        assertEquals("1d", CalendarEngine.formatCountdownChip(doctorTomorrow, rem.displayStartMs, dec8NineAm, zone))

        // 2. All-day birthday on Dec 8 (stored as UTC midnight) with 9:00 AM same-day reminder (-540m)
        val dec8UtcMidnight = java.time.ZonedDateTime.of(2026, 12, 8, 0, 0, 0, 0, java.time.ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val dec9UtcMidnight = java.time.ZonedDateTime.of(2026, 12, 9, 0, 0, 0, 0, java.time.ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val birthday = com.liveglance.app.engine.calendar.CalendarEventItem(
            eventId = 20L,
            title = "Amr's birthday",
            beginMs = dec8UtcMidnight,
            endMs = dec9UtcMidnight,
            location = "",
            description = "",
            allDay = true,
            reminderMinutes = listOf(-540)
        )
        val evalBday = CalendarEngine.evaluateEvents(
            events = listOf(birthday),
            defaultLeadMinutes = 30,
            nowMs = dec8NineAm,
            zone = zone
        )
        assertTrue(evalBday.activeDecision is com.liveglance.app.engine.calendar.CalendarAlertDecision.CustomReminder)
        val bdayRem = evalBday.activeDecision as com.liveglance.app.engine.calendar.CalendarAlertDecision.CustomReminder
        assertEquals("B-day", CalendarEngine.formatCountdownChip(birthday, bdayRem.displayStartMs, dec8NineAm, zone))

        // 3. All-day event with NO reminders is ignored (does not spam status bar)
        val holidayNoReminder = birthday.copy(eventId = 21L, title = "Public Holiday", reminderMinutes = emptyList())
        val evalHoliday = CalendarEngine.evaluateEvents(
            events = listOf(holidayNoReminder),
            defaultLeadMinutes = 30,
            nowMs = dec8NineAm,
            zone = zone
        )
        assertNull(evalHoliday.activeDecision)
    }

    @Test
    fun smartWeatherAlignsFullDayMinutely15TimestampsToCurrentTime() {
        val startOfDay = java.time.LocalDateTime.of(2026, 12, 8, 0, 0)
        val times = (0 until 192).map { idx -> startOfDay.plusMinutes(idx * 15L).toString() }
        // Heavy rain ONLY at 00:30–01:30 AM (slots 2..5), dry all afternoon
        val midnightRainOnly = DoubleArray(192) { idx -> if (idx in 2..5) 2.5 else 0.0 }.toList()
        val forecastDryAfternoon = OpenMeteoForecastResponse(
            current = CurrentWeather(temperature2m = 22.0, apparentTemperature = 22.0, precipitation = 0.0),
            minutely15 = Minutely15Data(time = times, precipitation = midnightRainOnly)
        )
        val twoPm = java.time.LocalDateTime.of(2026, 12, 8, 14, 0)
        assertEquals(
            SmartWeatherDecision.None,
            WeatherEvaluator.evaluateSmartWeather(
                forecast = forecastDryAfternoon,
                useFahrenheit = false,
                localHour = 14,
                dateKey = "2026-12-08",
                nowLocalDateTime = twoPm
            )
        )

        // Rain arriving at 14:30 (slot 58 = 14*4 + 2) for 30 minutes
        val afternoonRain = DoubleArray(192) { idx -> if (idx in 58..59) 1.8 else 0.0 }.toList()
        val forecastAfternoonRain = OpenMeteoForecastResponse(
            current = CurrentWeather(temperature2m = 19.0, apparentTemperature = 18.0, precipitation = 0.0),
            minutely15 = Minutely15Data(time = times, precipitation = afternoonRain)
        )
        val decision = WeatherEvaluator.evaluateSmartWeather(
            forecast = forecastAfternoonRain,
            useFahrenheit = false,
            localHour = 14,
            dateKey = "2026-12-08",
            nowLocalDateTime = twoPm
        )
        assertTrue(decision is SmartWeatherDecision.RainIncoming)
        val incoming = decision as SmartWeatherDecision.RainIncoming
        assertEquals(30, incoming.startsInMinutes)
        assertEquals(30, incoming.durationMinutes)
    }
}
