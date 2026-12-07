package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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
    }

    val offlineModeEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.OFFLINE_MODE] ?: false }
    val use2OptOptimization: Flow<Boolean> = context.dataStore.data.map { it[Keys.USE_2OPT] ?: true }
    val routeObjective: Flow<RouteObjective> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.ROUTE_OBJECTIVE] ?: RouteObjective.MAIS_RAPIDA.name
        runCatching { RouteObjective.valueOf(raw) }.getOrDefault(RouteObjective.MAIS_RAPIDA)
    }
    val darkThemeEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.DARK_THEME] ?: false }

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
}
