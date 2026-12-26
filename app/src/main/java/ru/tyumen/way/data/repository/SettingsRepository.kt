package ru.tyumen.way.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Пользовательский режим темы. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "tyumen_way_settings",
)

/** Настройки оформления: динамические цвета Monet и режим темы. */
class SettingsRepository(context: Context) {

    private val dataStore: DataStore<Preferences> = context.applicationContext.settingsDataStore

    private val safeData: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    val dynamicColors: Flow<Boolean> = safeData
        .map { preferences -> preferences[KEY_DYNAMIC_COLORS] ?: true }
        .distinctUntilChanged()

    val themeMode: Flow<ThemeMode> = safeData
        .map { preferences ->
            val stored = preferences[KEY_THEME_MODE]
            ThemeMode.entries.firstOrNull { it.name == stored } ?: ThemeMode.SYSTEM
        }
        .distinctUntilChanged()

    suspend fun setDynamicColors(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[KEY_DYNAMIC_COLORS] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { preferences -> preferences[KEY_THEME_MODE] = mode.name }
    }

    private companion object {
        val KEY_DYNAMIC_COLORS: Preferences.Key<Boolean> = booleanPreferencesKey("dynamic_colors")
        val KEY_THEME_MODE: Preferences.Key<String> = stringPreferencesKey("theme_mode")
    }
}
