package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.CurrencyOption
import com.example.domain.model.DistanceUnit
import com.example.domain.model.RegionSettings
import com.example.domain.model.RouteObjective
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "rotagrid_prefs")

class AppPreferences(private val context: Context) {

    private object Keys {
        val OFFLINE_MODE = booleanPreferencesKey("offline_mode_enabled")
        val USE_2OPT = booleanPreferencesKey("use_2opt_optimization")
        val ROUTE_OBJECTIVE = stringPreferencesKey("route_objective")
        val DARK_THEME = booleanPreferencesKey("dark_theme_enabled")
        val DISTANCE_UNIT = stringPreferencesKey("region_distance_unit")
        val CURRENCY_CODE = stringPreferencesKey("region_currency_code")
        val TIMEZONE_ID = stringPreferencesKey("region_timezone_id")
        val TARIFF_MULTIPLIER = doublePreferencesKey("region_tariff_multiplier")
    }

    val offlineModeEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.OFFLINE_MODE] ?: false }
    val use2OptOptimization: Flow<Boolean> = context.dataStore.data.map { it[Keys.USE_2OPT] ?: true }
    val routeObjective: Flow<RouteObjective> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.ROUTE_OBJECTIVE] ?: RouteObjective.MAIS_RAPIDA.name
        runCatching { RouteObjective.valueOf(raw) }.getOrDefault(RouteObjective.MAIS_RAPIDA)
    }
    val darkThemeEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.DARK_THEME] ?: false }

    val regionSettings: Flow<RegionSettings> = context.dataStore.data.map { prefs ->
        val unit = runCatching {
            DistanceUnit.valueOf(prefs[Keys.DISTANCE_UNIT] ?: DistanceUnit.KM.name)
        }.getOrDefault(DistanceUnit.KM)
        val currency = runCatching {
            CurrencyOption.valueOf(prefs[Keys.CURRENCY_CODE] ?: CurrencyOption.BRL.name)
        }.getOrDefault(CurrencyOption.BRL)
        val tz = prefs[Keys.TIMEZONE_ID]?.takeIf { it.isNotBlank() } ?: "America/Sao_Paulo"
        val mult = (prefs[Keys.TARIFF_MULTIPLIER] ?: 1.0).let {
            if (it.isFinite()) it.coerceIn(0.7, 2.0) else 1.0
        }
        RegionSettings(
            distanceUnit = unit,
            currency = currency,
            timeZoneId = tz,
            tariffMultiplier = mult
        )
    }

    suspend fun setOfflineMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OFFLINE_MODE] = enabled }
    }

    suspend fun setUse2Opt(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_2OPT] = enabled }
    }

    suspend fun setRouteObjective(objective: RouteObjective) {
        context.dataStore.edit { it[Keys.ROUTE_OBJECTIVE] = objective.name }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setDistanceUnit(unit: DistanceUnit) {
        context.dataStore.edit { it[Keys.DISTANCE_UNIT] = unit.name }
    }

    suspend fun setCurrency(currency: CurrencyOption) {
        context.dataStore.edit { it[Keys.CURRENCY_CODE] = currency.name }
    }

    suspend fun setTimeZoneId(timeZoneId: String) {
        context.dataStore.edit { it[Keys.TIMEZONE_ID] = timeZoneId.ifBlank { "America/Sao_Paulo" } }
    }

    suspend fun setTariffMultiplier(multiplier: Double) {
        val safe = if (multiplier.isFinite()) multiplier.coerceIn(0.7, 2.0) else 1.0
        context.dataStore.edit { it[Keys.TARIFF_MULTIPLIER] = safe }
    }
}
