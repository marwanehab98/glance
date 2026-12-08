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

private val AQI_THRESHOLD_RANGE = 50..300
private val FINANCE_THRESHOLD_RANGE = 0.5..25.0
private val CALENDAR_LEAD_RANGE = 5..120
private val HOUR_RANGE = 0..23
private val MINUTE_RANGE = 0..59

private val Context.liveGlanceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "liveglance_prefs"
)

private val Context.liveGlanceSecretsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "liveglance_secrets"
)

/**
 * Device-local state that must never leave the device (excluded from cloud backup and
 * device-to-device transfer in `data_extraction_rules.xml`), e.g. last known coarse location.
 */
private val Context.liveGlanceLocalDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "liveglance_local"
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
    val llmBackendPreference: String = "AUTO",
    val llmRuleCacheEnabled: Boolean = true
) {
    fun isEnabled(module: FeatureModule): Boolean = module in enabledModules
    fun shouldDismissOriginal(module: FeatureModule): Boolean = module in dismissOriginalModules
}

@Suppress("TooManyFunctions")
class PreferencesStore(
    private val dataStore: DataStore<Preferences>,
    private val secretsDataStore: DataStore<Preferences>,
    private val localDataStore: DataStore<Preferences>,
    private val cipher: SecretCipher = AndroidKeystoreCipher()
) {

    constructor(context: Context) : this(
        dataStore = context.applicationContext.liveGlanceDataStore,
        secretsDataStore = context.applicationContext.liveGlanceSecretsDataStore,
        localDataStore = context.applicationContext.liveGlanceLocalDataStore
    )

    @Volatile
    private var cachedSettings: AppSettings? = null

    @Volatile
    private var legacyKeysMigrated = false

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
        val LLM_RULE_CACHE_ENABLED = booleanPreferencesKey("llm_rule_cache_enabled")
    }

    private val safeMainFlow: Flow<Preferences> = dataStore.data.catch { err ->
        if (err is IOException) emit(emptyPreferences()) else throw err
    }

    private val safeSecretsFlow: Flow<Preferences> = secretsDataStore.data.catch { err ->
        if (err is IOException) emit(emptyPreferences()) else throw err
    }

    private val safeLocalFlow: Flow<Preferences> = localDataStore.data.catch { err ->
        if (err is IOException) emit(emptyPreferences()) else throw err
    }

    val settingsFlow: Flow<AppSettings> = combine(safeMainFlow, safeSecretsFlow, safeLocalFlow) { prefs, secrets, local ->
        mapPrefs(prefs, secrets, local)
    }.onEach { mapped ->
        cachedSettings = mapped
    }

    suspend fun currentSettings(): AppSettings {
        migrateLegacyKeysIfNeeded()
        return settingsFlow.first()
    }

    /**
     * Zero-I/O fast path for latency-sensitive hardware callbacks (Flashlight, Bluetooth,
     * NotificationListener). Returns this instance's in-memory cached settings once warmed up;
     * all callers share the single `AppContainer.preferencesStore`, so every write refreshes it.
     */
    suspend fun fastCurrentSettings(): AppSettings = cachedSettings ?: currentSettings()

    /**
     * One-way migrations out of the cloud-backed `liveglance_prefs` store:
     *  - legacy plaintext API keys → AES-GCM ciphertext in `liveglance_secrets`
     *  - last known coarse location → non-backed-up `liveglance_local`
     */
    private suspend fun migrateLegacyKeysIfNeeded() {
        if (legacyKeysMigrated) return
        val currentMain = safeMainFlow.first()
        val legacyWeather = currentMain[Keys.LEGACY_WEATHER_API_KEY].orEmpty().trim()
        val hasLegacySecrets = currentMain.contains(Keys.LEGACY_WEATHER_API_KEY) ||
            currentMain.contains(Keys.LEGACY_FLIGHT_API_KEY)
        val legacyLat = currentMain[Keys.LAST_LAT]
        val legacyLon = currentMain[Keys.LAST_LON]
        val hasLegacyLocation = currentMain.contains(Keys.LAST_LAT) || currentMain.contains(Keys.LAST_LON)

        if (legacyWeather.isNotEmpty()) {
            val encrypted = cipher.encrypt(legacyWeather)
            secretsDataStore.edit { it[Keys.ENCRYPTED_WEATHER_API_KEY] = encrypted }
        }
        if (legacyLat != null && legacyLon != null) {
            localDataStore.edit { local ->
                // Never clobber a fresher fix that was already written to the local store
                if (!local.contains(Keys.LAST_LAT) || !local.contains(Keys.LAST_LON)) {
                    local[Keys.LAST_LAT] = legacyLat
                    local[Keys.LAST_LON] = legacyLon
                }
            }
        }
        if (hasLegacySecrets || hasLegacyLocation) {
            dataStore.edit {
                it.remove(Keys.LEGACY_WEATHER_API_KEY)
                it.remove(Keys.LEGACY_FLIGHT_API_KEY)
                it.remove(Keys.LAST_LAT)
                it.remove(Keys.LAST_LON)
            }
        }
        legacyKeysMigrated = true
    }

    @Suppress("CyclomaticComplexMethod")
    private fun mapPrefs(prefs: Preferences, secrets: Preferences, local: Preferences): AppSettings {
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
            lastLat = local[Keys.LAST_LAT] ?: prefs[Keys.LAST_LAT],
            lastLon = local[Keys.LAST_LON] ?: prefs[Keys.LAST_LON],
            selectedLlmModelId = prefs[Keys.SELECTED_LLM_MODEL_ID] ?: "",
            llmBackendPreference = prefs[Keys.LLM_BACKEND_PREF] ?: "AUTO",
            llmRuleCacheEnabled = prefs[Keys.LLM_RULE_CACHE_ENABLED] ?: true
        )
    }

    private suspend fun editAndCache(transform: (MutablePreferences) -> Unit) {
        val updatedMain = dataStore.edit(transform)
        cachedSettings = mapPrefs(updatedMain, safeSecretsFlow.first(), safeLocalFlow.first())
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
        editAndCache { it[Keys.AQI_THRESHOLD] = threshold.coerceIn(AQI_THRESHOLD_RANGE) }
    }

    suspend fun setAqiAlerting(active: Boolean) {
        editAndCache { it[Keys.IS_AQI_ALERTING] = active }
    }

    suspend fun setFinanceThreshold(percent: Double) {
        editAndCache { it[Keys.FINANCE_THRESHOLD] = percent.coerceIn(FINANCE_THRESHOLD_RANGE) }
    }

    suspend fun setCalendarLeadMinutes(minutes: Int) {
        editAndCache { it[Keys.CALENDAR_LEAD_MINUTES] = minutes.coerceIn(CALENDAR_LEAD_RANGE) }
    }

    suspend fun setLocalBedtime(enabled: Boolean, hour: Int, minute: Int) {
        editAndCache {
            it[Keys.LOCAL_BEDTIME_ENABLED] = enabled
            it[Keys.LOCAL_BEDTIME_HOUR] = hour.coerceIn(HOUR_RANGE)
            it[Keys.LOCAL_BEDTIME_MINUTE] = minute.coerceIn(MINUTE_RANGE)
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
        cachedSettings = mapPrefs(updatedMain, updatedSecrets, safeLocalFlow.first())
    }

    /** Persists the last coarse fix exclusively to the non-backed-up local store. */
    suspend fun saveLastLocation(lat: Double, lon: Double) {
        val updatedLocal = localDataStore.edit {
            it[Keys.LAST_LAT] = lat
            it[Keys.LAST_LON] = lon
        }
        cachedSettings = mapPrefs(safeMainFlow.first(), safeSecretsFlow.first(), updatedLocal)
    }

    suspend fun setSelectedLlmModelId(modelId: String) {
        editAndCache { it[Keys.SELECTED_LLM_MODEL_ID] = modelId.trim() }
    }

    suspend fun setLlmBackendPreference(backend: String) {
        editAndCache { it[Keys.LLM_BACKEND_PREF] = backend.uppercase(Locale.ROOT) }
    }

    suspend fun setLlmRuleCacheEnabled(enabled: Boolean) {
        editAndCache { it[Keys.LLM_RULE_CACHE_ENABLED] = enabled }
    }
}
