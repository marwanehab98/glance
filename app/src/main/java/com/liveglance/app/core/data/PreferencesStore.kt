package com.liveglance.app.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.liveGlanceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "liveglance_prefs"
)

data class AppSettings(
    val enabledModules: Set<FeatureModule> = emptySet(),
    val dismissOriginalModules: Set<FeatureModule> = emptySet(),
    val useFahrenheit: Boolean = false,
    val aqiThreshold: Int = 100,
    val financeMoveThresholdPercent: Double = 3.0,
    val calendarLeadMinutes: Int = 30,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val localBedtimeEnabled: Boolean = false,
    val localBedtimeHour: Int = 23,
    val localBedtimeMinute: Int = 0,
    val weatherApiKey: String = "",
    val flightApiKey: String = "",
    val lastLat: Double? = null,
    val lastLon: Double? = null,
    val selectedLlmModelId: String = "",
    val llmBackendPreference: String = "AUTO"
) {
    fun isEnabled(module: FeatureModule): Boolean = module in enabledModules
    fun shouldDismissOriginal(module: FeatureModule): Boolean = module in dismissOriginalModules
}

class PreferencesStore(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.liveGlanceDataStore)

    private object Keys {
        fun moduleKey(module: FeatureModule) = booleanPreferencesKey("module_${module.key}")
        fun dismissOriginalKey(module: FeatureModule) = booleanPreferencesKey("dismiss_orig_${module.key}")
        val USE_FAHRENHEIT = booleanPreferencesKey("use_fahrenheit")
        val AQI_THRESHOLD = intPreferencesKey("aqi_threshold")
        val FINANCE_THRESHOLD = doublePreferencesKey("finance_threshold_pct")
        val CALENDAR_LEAD_MINUTES = intPreferencesKey("calendar_lead_minutes")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START_HOUR = intPreferencesKey("quiet_start_hour")
        val QUIET_END_HOUR = intPreferencesKey("quiet_end_hour")
        val LOCAL_BEDTIME_ENABLED = booleanPreferencesKey("local_bedtime_enabled")
        val LOCAL_BEDTIME_HOUR = intPreferencesKey("local_bedtime_hour")
        val LOCAL_BEDTIME_MINUTE = intPreferencesKey("local_bedtime_minute")
        val WEATHER_API_KEY = stringPreferencesKey("weather_api_key")
        val FLIGHT_API_KEY = stringPreferencesKey("flight_api_key")
        val LAST_LAT = doublePreferencesKey("last_lat")
        val LAST_LON = doublePreferencesKey("last_lon")
        val SELECTED_LLM_MODEL_ID = stringPreferencesKey("selected_llm_model_id")
        val LLM_BACKEND_PREF = stringPreferencesKey("llm_backend_pref")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        mapPrefs(prefs).also { cachedSettings = it }
    }

    suspend fun currentSettings(): AppSettings = settingsFlow.first()

    /**
     * Zero-I/O fast path for latency-sensitive hardware callbacks (Flashlight, Bluetooth,
     * NotificationListener). Returns the in-memory cached settings once warmed up.
     */
    suspend fun fastCurrentSettings(): AppSettings = cachedSettings ?: currentSettings()

    private fun mapPrefs(prefs: Preferences): AppSettings {
        val enabled = FeatureModule.entries.filterTo(mutableSetOf()) { module ->
            prefs[Keys.moduleKey(module)] ?: false
        }
        val dismissOriginal = FeatureModule.listenerDependentModules.filterTo(mutableSetOf()) { module ->
            prefs[Keys.dismissOriginalKey(module)] ?: false
        }
        return AppSettings(
            enabledModules = enabled,
            dismissOriginalModules = dismissOriginal,
            useFahrenheit = prefs[Keys.USE_FAHRENHEIT] ?: false,
            aqiThreshold = prefs[Keys.AQI_THRESHOLD] ?: 100,
            financeMoveThresholdPercent = prefs[Keys.FINANCE_THRESHOLD] ?: 3.0,
            calendarLeadMinutes = prefs[Keys.CALENDAR_LEAD_MINUTES] ?: 30,
            quietHoursEnabled = prefs[Keys.QUIET_HOURS_ENABLED] ?: false,
            quietStartHour = prefs[Keys.QUIET_START_HOUR] ?: 23,
            quietEndHour = prefs[Keys.QUIET_END_HOUR] ?: 7,
            localBedtimeEnabled = prefs[Keys.LOCAL_BEDTIME_ENABLED] ?: false,
            localBedtimeHour = prefs[Keys.LOCAL_BEDTIME_HOUR] ?: 23,
            localBedtimeMinute = prefs[Keys.LOCAL_BEDTIME_MINUTE] ?: 0,
            weatherApiKey = prefs[Keys.WEATHER_API_KEY] ?: "",
            flightApiKey = prefs[Keys.FLIGHT_API_KEY] ?: "",
            lastLat = prefs[Keys.LAST_LAT],
            lastLon = prefs[Keys.LAST_LON],
            selectedLlmModelId = prefs[Keys.SELECTED_LLM_MODEL_ID] ?: "",
            llmBackendPreference = prefs[Keys.LLM_BACKEND_PREF] ?: "AUTO"
        )
    }

    private suspend fun editAndCache(transform: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        val updated = dataStore.edit(transform)
        cachedSettings = mapPrefs(updated)
    }

    suspend fun setModuleEnabled(module: FeatureModule, enabled: Boolean) {
        editAndCache { it[Keys.moduleKey(module)] = enabled }
    }

    suspend fun setDismissOriginal(module: FeatureModule, dismiss: Boolean) {
        editAndCache { it[Keys.dismissOriginalKey(module)] = dismiss }
    }

    suspend fun setUseFahrenheit(value: Boolean) {
        editAndCache { it[Keys.USE_FAHRENHEIT] = value }
    }

    suspend fun setAqiThreshold(threshold: Int) {
        editAndCache { it[Keys.AQI_THRESHOLD] = threshold.coerceIn(50, 300) }
    }

    suspend fun setFinanceThreshold(percent: Double) {
        editAndCache { it[Keys.FINANCE_THRESHOLD] = percent.coerceIn(0.5, 25.0) }
    }

    suspend fun setCalendarLeadMinutes(minutes: Int) {
        editAndCache { it[Keys.CALENDAR_LEAD_MINUTES] = minutes.coerceIn(5, 120) }
    }

    suspend fun setQuietHours(enabled: Boolean, startHour: Int, endHour: Int) {
        editAndCache {
            it[Keys.QUIET_HOURS_ENABLED] = enabled
            it[Keys.QUIET_START_HOUR] = startHour.coerceIn(0, 23)
            it[Keys.QUIET_END_HOUR] = endHour.coerceIn(0, 23)
        }
    }

    suspend fun setLocalBedtime(enabled: Boolean, hour: Int, minute: Int) {
        editAndCache {
            it[Keys.LOCAL_BEDTIME_ENABLED] = enabled
            it[Keys.LOCAL_BEDTIME_HOUR] = hour.coerceIn(0, 23)
            it[Keys.LOCAL_BEDTIME_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setWeatherApiKey(key: String) {
        editAndCache { it[Keys.WEATHER_API_KEY] = key.trim() }
    }

    suspend fun setFlightApiKey(key: String) {
        editAndCache { it[Keys.FLIGHT_API_KEY] = key.trim() }
    }

    suspend fun saveLastLocation(lat: Double, lon: Double) {
        editAndCache {
            it[Keys.LAST_LAT] = lat
            it[Keys.LAST_LON] = lon
        }
    }

    suspend fun setSelectedLlmModelId(modelId: String) {
        editAndCache { it[Keys.SELECTED_LLM_MODEL_ID] = modelId.trim() }
    }

    suspend fun setLlmBackendPreference(backend: String) {
        editAndCache { it[Keys.LLM_BACKEND_PREF] = backend.uppercase() }
    }

    companion object {
        @Volatile
        private var cachedSettings: AppSettings? = null

        internal fun clearCacheForTests() {
            cachedSettings = null
        }
    }
}
