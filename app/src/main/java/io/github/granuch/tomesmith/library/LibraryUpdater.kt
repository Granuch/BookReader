package io.github.granuch.tomesmith.library

import android.util.Log
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.LibraryScanner
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.OwnCovers
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class ScanState {
    IDLE,
    RUNNING,

    /** The user or the system has withdrawn the permission: the folder has to be chosen again. */
    NO_ACCESS,

    /** The permission is there, but the folder does not answer, for example a removed memory card. */
    FAILED,
}

/**
 * Decides when the folder is scanned. It lives as long as the app, so leaving the screen does not
 * interrupt a scan. All calls have to come from the main thread.
 */
class LibraryUpdater(
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val scanner: LibraryScanner,
    private val own: OwnBooks,
    private val access: FolderAccess,
    private val ownCovers: OwnCovers,
) {
    private val _state = MutableStateFlow(ScanState.IDLE)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var job: Job? = null

    /** Looks for changes in the folder. Does nothing while a scan is running. */
    fun refresh() {
        if (job?.isActive == true) return
        job = scope.launch { scan() }
    }

    fun chooseFolder(folder: String) {
        val previous = job
        job = scope.launch {
            previous?.cancelAndJoin()
            access.keep(folder)
            val old = settings.folder.first()
            settings.setFolder(folder)
            if (old != null && old != folder && old != settings.backupFolder.first()) access.release(old)
            scan()
        }
    }

    private suspend fun scan() {
        try {
            ownCovers.tidy()
        } catch (e: IOException) {
            // The library draws a cover instead.
            Log.w(TAG, "A chosen cover cannot be stored", e)
        }
        val folder = settings.folder.first()
        if (folder == null) {
            own.tidy()
            return
        }
        if (!access.has(folder)) {
            _state.value = ScanState.NO_ACCESS
            return
        }
        _state.value = ScanState.RUNNING
        _state.value = try {
            scanner.scan(access.open(folder))
            own.tidy()
            ScanState.IDLE
        } catch (e: IOException) {
            Log.w(TAG, "Cannot scan the book folder", e)
            if (access.has(folder)) ScanState.FAILED else ScanState.NO_ACCESS
        }
    }

    private companion object {
        const val TAG = "LibraryUpdater"
    }
}
