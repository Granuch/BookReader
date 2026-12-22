package com.bookreader.app.settings

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class AppTheme { SYSTEM, LIGHT, DARK }

class SettingsStore(private val store: DataStore<Preferences>) {
    /** Address of the folder with the books, or null until the user has chosen one. */
    val folder: Flow<String?> = store.data.map { it[FOLDER] }.distinctUntilChanged()

    val theme: Flow<AppTheme> = store.data
        .map { settings -> AppTheme.entries.find { it.name == settings[THEME] } ?: AppTheme.SYSTEM }
        .distinctUntilChanged()

    suspend fun setFolder(folder: String) {
        store.edit { it[FOLDER] = folder }
    }

    suspend fun setTheme(theme: AppTheme) {
        store.edit { it[THEME] = theme.name }
    }

    companion object {
        private const val TAG = "SettingsStore"
        private val FOLDER = stringPreferencesKey("folder")
        private val THEME = stringPreferencesKey("theme")

        /** [file] must end with `.preferences_pb`, and only one store may use it at a time. */
        fun open(file: File) = SettingsStore(
            PreferenceDataStoreFactory.create(
                // Without this a damaged file would stop the app from starting at all. The user sees
                // the loss, because the app asks for the book folder again.
                corruptionHandler = ReplaceFileCorruptionHandler {
                    Log.e(TAG, "The settings file is damaged and was reset", it)
                    emptyPreferences()
                },
                produceFile = { file },
            ),
        )
    }
}
