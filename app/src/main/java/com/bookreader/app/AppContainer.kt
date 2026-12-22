package com.bookreader.app

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.util.Xml
import com.bookreader.app.backup.BackupArchive
import com.bookreader.app.backup.BackupManager
import com.bookreader.app.book.EpubParser
import com.bookreader.app.book.Fb2Parser
import com.bookreader.app.data.AppDatabase
import com.bookreader.app.data.CoverStore
import com.bookreader.app.data.LibraryScanner
import com.bookreader.app.data.SafFolderAccess
import com.bookreader.app.library.LibraryUpdater
import com.bookreader.app.reader.BookOpener
import com.bookreader.app.reader.ReadingRecorder
import com.bookreader.app.settings.AppTheme
import com.bookreader.app.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BookReaderApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.applyTheme()
    }
}

/** Creates the parts of the app and connects them. There is one for the whole app. */
class AppContainer(private val context: Context) {
    /** For work that must outlive a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val database = run {
        AppDatabase.finishRestore(context)
        AppDatabase.open(context)
    }
    val library = database.library()
    val reading = database.reading()
    val settings = SettingsStore.open(File(context.filesDir, "settings.preferences_pb"))
    val covers = CoverStore(File(context.filesDir, "covers"))

    private val fb2 = Fb2Parser { Xml.newPullParser() }
    private val epub = EpubParser()
    private val access = SafFolderAccess(context.contentResolver)

    val updater = LibraryUpdater(scope, settings, LibraryScanner(library, covers, fb2, epub, File(context.cacheDir, "scan")), access)
    val opener = BookOpener(library, settings, access, fb2, epub, File(context.cacheDir, "reader"))
    val recorder = ReadingRecorder(scope, library, reading)
    val backups = BackupManager(
        scope, database, settings, access, BackupArchive(context), File(context.cacheDir, "backup"), AppDatabase.pendingRestore(context),
    )

    /** Saves the time of the last page and then, once a day, everything. */
    fun readingPaused() {
        val saving = recorder.paused()
        scope.launch {
            saving?.join()
            backups.backUpIfDue()
        }
    }

    /** Starts the app from the beginning, because the open database is about to be replaced. */
    fun restart() {
        val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)?.component)
        context.startActivity(Intent.makeRestartActivityTask(launch))
        Runtime.getRuntime().exit(0)
    }

    /**
     * Hands the chosen theme to Android, which remembers it. This way even the window shown before
     * the first frame has the right color.
     */
    fun applyTheme() {
        val manager = context.getSystemService(UiModeManager::class.java)
        scope.launch {
            settings.theme.collect { theme ->
                manager.setApplicationNightMode(
                    when (theme) {
                        // For a single app "auto" means the same as the rest of the phone.
                        AppTheme.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                        AppTheme.LIGHT -> UiModeManager.MODE_NIGHT_NO
                        AppTheme.DARK -> UiModeManager.MODE_NIGHT_YES
                    },
                )
            }
        }
    }
}
