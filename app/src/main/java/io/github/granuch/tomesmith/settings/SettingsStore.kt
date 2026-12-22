package io.github.granuch.tomesmith.settings

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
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

    val backupFolder: Flow<String?> = store.data.map { it[BACKUP_FOLDER] }.distinctUntilChanged()

    val lastBackupAt: Flow<Long?> = store.data.map { it[LAST_BACKUP] }.distinctUntilChanged()

    suspend fun setFolder(folder: String) {
        store.edit { it[FOLDER] = folder }
    }

    suspend fun setTheme(theme: AppTheme) {
        store.edit { it[THEME] = theme.name }
    }

    /** The time belongs to the folder: a new folder has no backup yet. */
    suspend fun setBackupFolder(folder: String) {
        store.edit {
            if (it[BACKUP_FOLDER] != folder) it.remove(LAST_BACKUP)
            it[BACKUP_FOLDER] = folder
        }
    }

    suspend fun setLastBackupAt(time: Long) {
        store.edit { it[LAST_BACKUP] = time }
    }

    companion object {
        private const val TAG = "SettingsStore"
        private val FOLDER = stringPreferencesKey("folder")
        private val BACKUP_FOLDER = stringPreferencesKey("backupFolder")
        private val LAST_BACKUP = longPreferencesKey("lastBackupAt")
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
