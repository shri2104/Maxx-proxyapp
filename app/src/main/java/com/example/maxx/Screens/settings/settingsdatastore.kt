package com.example.maxx.Screens.settings



import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")


object SettingsKeys {
    val DARK_MODE = booleanPreferencesKey("dark_mode")
    val LANGUAGE = stringPreferencesKey("language")
}

class SettingsDataStore(private val context: Context) {

    val darkModeFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[SettingsKeys.DARK_MODE] ?: false
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { it[SettingsKeys.DARK_MODE] = enabled }
    }

    val languageFlow: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[SettingsKeys.LANGUAGE] ?: "en"
    }

    suspend fun setLanguage(languageCode: String) {
        context.dataStore.edit { it[SettingsKeys.LANGUAGE] = languageCode }
    }
}
