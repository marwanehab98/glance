package com.liveglance.app.core.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import java.io.IOException
import java.util.Locale

private val Context.liveGlanceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "liveglance_prefs"
)

private val Context.liveGlanceSecretsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "liveglance_secrets"
)

@Immutable
data class AppSettings(
    val enabledModules: Set<FeatureModule> = emptySet(),
    val dismissOriginalModules: Set<FeatureModule> = emptySet(),
    val useFahrenheit: Boolean = false,
    val aqiThreshold: Int = 100,
    val isAqiAlerting: Boolean = false,
    val financeMoveThresholdPercent: Double = 3.0,
    val calendarLeadMinutes: Int = 30,
    val localBedtimeEnabled: Boolean = false,
    val localBedtimeHour: Int = 23,
    val localBedtimeMinute: Int = 0,
    val weatherApiKey: String = "",
    val lastLat: Double? = null,
    val lastLon: Double? = null,
    val selectedLlmModelId: String = "",
    val llmBackendPreference: String = "AUTO"
) {
    fun isEnabled(module: FeatureModule): Boolean = module in enabledModules
    fun shouldDismissOriginal(module: FeatureModule): Boolean = module in dismissOriginalModules
}

class PreferencesStore(
    private val dataStore: DataStore<Preferences>,
    private val secretsDataStore: DataStore<Preferences>,
    private val cipher: SecretCipher = AndroidKeystoreCipher()
) {

    constructor(context: Context) : this(
        dataStore = context.applicationContext.liveGlanceDataStore,
        secretsDataStore = context.applicationContext.liveGlanceSecretsDataStore
    )

    @Volatile
    private var cachedSettings: AppSettings? = null

    private object Keys {
        fun moduleKey(module: FeatureModule) = booleanPreferencesKey("module_${module.key}")
        fun dismissOriginalKey(module: FeatureModule) = booleanPreferencesKey("dismiss_orig_${module.key}")
        val USE_FAHRENHEIT = booleanPreferencesKey("use_fahrenheit")
        val AQI_THRESHOLD = intPreferencesKey("aqi_threshold")
        val IS_AQI_ALERTING = booleanPreferencesKey("is_aqi_alerting")
        val FINANCE_THRESHOLD = doublePreferencesKey("finance_threshold_pct")
        val CALENDAR_LEAD_MINUTES = intPreferencesKey("calendar_lead_minutes")
        val LOCAL_BEDTIME_ENABLED = booleanPreferencesKey("local_bedtime_enabled")
        val LOCAL_BEDTIME_HOUR = intPreferencesKey("local_bedtime_hour")
        val LOCAL_BEDTIME_MINUTE = intPreferencesKey("local_bedtime_minute")
        val LEGACY_WEATHER_API_KEY = stringPreferencesKey("weather_api_key")
        val LEGACY_FLIGHT_API_KEY = stringPreferencesKey("flight_api_key")
        val ENCRYPTED_WEATHER_API_KEY = stringPreferencesKey("enc_weather_api_key")
        val LAST_LAT = doublePreferencesKey("last_lat")
        val LAST_LON = doublePreferencesKey("last_lon")
        val SELECTED_LLM_MODEL_ID = stringPreferencesKey("selected_llm_model_id")
        val LLM_BACKEND_PREF = stringPreferencesKey("llm_backend_pref")
    }

    private val safeMainFlow: Flow<Preferences> = dataStore.data.catch { err ->
        if (err is IOException) emit(emptyPreferences()) else throw err
    }

    private val safeSecretsFlow: Flow<Preferences> = secretsDataStore.data.catch { err ->
        if (err is IOException) emit(emptyPreferences()) else throw err
    }

    val settingsFlow: Flow<AppSettings> = combine(safeMainFlow, safeSecretsFlow) { prefs, secrets ->
        mapPrefs(prefs, secrets)
    }.onEach { mapped ->
        cachedSettings = mapped
        globalFastCache = mapped
    }

    suspend fun currentSettings(): AppSettings {
        migrateLegacyPlaintextSecretsIfNeeded()
        return settingsFlow.first()
    }

    /**
     * Zero-I/O fast path for latency-sensitive hardware callbacks (Flashlight, Bluetooth,
     * NotificationListener). Returns the in-memory cached settings once warmed up.
     */
    suspend fun fastCurrentSettings(): AppSettings = cachedSettings ?: globalFastCache ?: currentSettings()

    private suspend fun migrateLegacyPlaintextSecretsIfNeeded() {
        val currentMain = safeMainFlow.first()
        val legacyWeather = currentMain[Keys.LEGACY_WEATHER_API_KEY].orEmpty().trim()
        val hasLegacyFlight = currentMain.contains(Keys.LEGACY_FLIGHT_API_KEY)
        if (legacyWeather.isEmpty() && !hasLegacyFlight && !currentMain.contains(Keys.LEGACY_WEATHER_API_KEY)) {
            return
        }
        if (legacyWeather.isNotEmpty()) {
            val encrypted = cipher.encrypt(legacyWeather)
            secretsDataStore.edit { it[Keys.ENCRYPTED_WEATHER_API_KEY] = encrypted }
        }
        dataStore.edit {
            it.remove(Keys.LEGACY_WEATHER_API_KEY)
            it.remove(Keys.LEGACY_FLIGHT_API_KEY)
        }
    }

    private fun mapPrefs(prefs: Preferences, secrets: Preferences): AppSettings {
        val enabled = FeatureModule.entries.filterTo(mutableSetOf()) { module ->
            prefs[Keys.moduleKey(module)] ?: false
        }
        val dismissOriginal = FeatureModule.listenerDependentModules.filterTo(mutableSetOf()) { module ->
            prefs[Keys.dismissOriginalKey(module)] ?: false
        }
        val encWeather = secrets[Keys.ENCRYPTED_WEATHER_API_KEY].orEmpty()
        val decryptedWeather = when {
            encWeather.isNotEmpty() -> cipher.decrypt(encWeather).orEmpty()
            else -> prefs[Keys.LEGACY_WEATHER_API_KEY].orEmpty().trim()
        }
        return AppSettings(
            enabledModules = enabled.toSet(),
            dismissOriginalModules = dismissOriginal.toSet(),
            useFahrenheit = prefs[Keys.USE_FAHRENHEIT] ?: false,
            aqiThreshold = prefs[Keys.AQI_THRESHOLD] ?: 100,
            isAqiAlerting = prefs[Keys.IS_AQI_ALERTING] ?: false,
            financeMoveThresholdPercent = prefs[Keys.FINANCE_THRESHOLD] ?: 3.0,
            calendarLeadMinutes = prefs[Keys.CALENDAR_LEAD_MINUTES] ?: 30,
            localBedtimeEnabled = prefs[Keys.LOCAL_BEDTIME_ENABLED] ?: false,
            localBedtimeHour = prefs[Keys.LOCAL_BEDTIME_HOUR] ?: 23,
            localBedtimeMinute = prefs[Keys.LOCAL_BEDTIME_MINUTE] ?: 0,
            weatherApiKey = decryptedWeather,
            lastLat = prefs[Keys.LAST_LAT],
            lastLon = prefs[Keys.LAST_LON],
            selectedLlmModelId = prefs[Keys.SELECTED_LLM_MODEL_ID] ?: "",
            llmBackendPreference = prefs[Keys.LLM_BACKEND_PREF] ?: "AUTO"
        )
    }

    private suspend fun editAndCache(transform: (MutablePreferences) -> Unit) {
        val updatedMain = dataStore.edit(transform)
        val currentSecrets = safeSecretsFlow.first()
        mapPrefs(updatedMain, currentSecrets).also {
            cachedSettings = it
            globalFastCache = it
        }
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

    suspend fun setAqiAlerting(active: Boolean) {
        editAndCache { it[Keys.IS_AQI_ALERTING] = active }
    }

    suspend fun setFinanceThreshold(percent: Double) {
        editAndCache { it[Keys.FINANCE_THRESHOLD] = percent.coerceIn(0.5, 25.0) }
    }

    suspend fun setCalendarLeadMinutes(minutes: Int) {
        editAndCache { it[Keys.CALENDAR_LEAD_MINUTES] = minutes.coerceIn(5, 120) }
    }

    suspend fun setLocalBedtime(enabled: Boolean, hour: Int, minute: Int) {
        editAndCache {
            it[Keys.LOCAL_BEDTIME_ENABLED] = enabled
            it[Keys.LOCAL_BEDTIME_HOUR] = hour.coerceIn(0, 23)
            it[Keys.LOCAL_BEDTIME_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setWeatherApiKey(key: String) {
        val trimmed = key.trim()
        val updatedSecrets = secretsDataStore.edit {
            if (trimmed.isEmpty()) {
                it.remove(Keys.ENCRYPTED_WEATHER_API_KEY)
            } else {
                it[Keys.ENCRYPTED_WEATHER_API_KEY] = cipher.encrypt(trimmed)
            }
        }
        val updatedMain = dataStore.edit {
            it.remove(Keys.LEGACY_WEATHER_API_KEY)
        }
        mapPrefs(updatedMain, updatedSecrets).also {
            cachedSettings = it
            globalFastCache = it
        }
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
        editAndCache { it[Keys.LLM_BACKEND_PREF] = backend.uppercase(Locale.ROOT) }
    }

    companion object {
        @Volatile
        private var globalFastCache: AppSettings? = null

        internal fun clearCacheForTests() {
            globalFastCache = null
        }
    }
}
