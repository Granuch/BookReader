package io.github.granuch.tomesmith

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.util.Log
import android.util.Xml
import io.github.granuch.tomesmith.backup.BackupArchive
import io.github.granuch.tomesmith.backup.BackupManager
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.BookRemover
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.LibraryScanner
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.OwnCovers
import io.github.granuch.tomesmith.data.SafFolderAccess
import io.github.granuch.tomesmith.library.BookSearch
import io.github.granuch.tomesmith.library.LibraryUpdater
import io.github.granuch.tomesmith.library.ProgressTransfer
import io.github.granuch.tomesmith.library.SeriesFinder
import io.github.granuch.tomesmith.library.VersionCleaner
import io.github.granuch.tomesmith.library.volumeToOffer
import io.github.granuch.tomesmith.reader.BookOpener
import io.github.granuch.tomesmith.reader.FontStore
import io.github.granuch.tomesmith.reader.ReadingRecorder
import io.github.granuch.tomesmith.settings.AppTheme
import io.github.granuch.tomesmith.settings.SettingsStore
import io.github.granuch.tomesmith.settings.installedVersion
import io.github.granuch.tomesmith.update.AppUpdater
import io.github.granuch.tomesmith.update.Downloads
import io.github.granuch.tomesmith.update.Greeter
import io.github.granuch.tomesmith.update.Installer
import io.github.granuch.tomesmith.upload.BookReceiver
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TomesmithApp : Application() {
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
    val notes = database.notes()
    val settings = SettingsStore.open(File(context.filesDir, "settings.preferences_pb"))
    val covers = CoverStore(File(context.filesDir, "covers"))

    private val fb2 = Fb2Parser { Xml.newPullParser() }
    private val epub = EpubParser()
    private val access = SafFolderAccess(context.contentResolver)

    private val indexer = BookIndexer(library, covers, fb2, epub)
    val ownCovers = OwnCovers(library, covers)
    val ownBooks = OwnBooks(library, indexer, File(context.filesDir, "books"), { settings.folder.first()?.let(access::has) == true })
    val receiver = BookReceiver(ownBooks, context.filesDir)
    val remover = BookRemover(library, settings, access, ownBooks)
    val updater = LibraryUpdater(scope, settings, LibraryScanner(library, indexer, File(context.cacheDir, "scan")), ownBooks, access, ownCovers)
    val opener = BookOpener(library, settings, access, ownBooks, fb2, epub, File(context.cacheDir, "reader"))
    val fonts = FontStore(context.assets, context.contentResolver, File(context.filesDir, "fonts"))
    val transfer = ProgressTransfer(library, reading, opener)
    val series = SeriesFinder(library, opener)
    val search = BookSearch(library, opener)
    val versionCleaner = VersionCleaner(library, reading, notes, opener, remover)
    val recorder = ReadingRecorder(scope, library, reading)
    val backups = BackupManager(
        scope, database, settings, access, BackupArchive(context), ownBooks, File(context.cacheDir, "backup"), AppDatabase.pendingRestore(context),
    )

    val appUpdater = AppUpdater(scope, File(context.cacheDir, "update"), Downloads(), Installer(context), settings, backups::backUpAndTell) {
        recorder.finishSaving()
        mergeJournal()
    }
    val greeter = Greeter(scope, settings, installedVersion(context), Installer.wasUpdated(context)) {
        context.assets.open("CHANGELOG.md").use { it.readBytes().decodeToString() }
    }

    /**
     * The book to open on launch. After a restore into a fresh app there are books but no folder yet;
     * then the library has to come first and ask for it. It also comes first after the end of a volume,
     * because it offers the next one there.
     */
    suspend fun bookToOpen(): Long? = reading.lastBook()?.takeIf { opener.isAvailable(it) && volumeToOffer(library.books().first()) == null }

    /** Saves the time of the last page and then, once a day, everything. */
    fun readingPaused() {
        val saving = recorder.paused()
        lastPage = saving
        scope.launch {
            saving?.join()
            backups.backUpIfDue()
        }
    }

    private var lastPage: Job? = null

    /** The app is not seen any more. */
    fun left() {
        scope.launch {
            lastPage?.join()
            mergeJournal()
        }
    }

    private suspend fun mergeJournal() {
        try {
            if (!database.mergeJournal()) Log.i("AppContainer", "The database is in use, its journal stays for now")
        } catch (e: SQLException) {
            Log.w("AppContainer", "The journal of the database cannot be merged", e)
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
