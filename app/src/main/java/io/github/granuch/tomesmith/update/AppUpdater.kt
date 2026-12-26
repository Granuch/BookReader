package io.github.granuch.tomesmith.update

import android.util.Log
import io.github.granuch.tomesmith.backup.BackupState
import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

sealed interface UpdateState {
    data object Closed : UpdateState

    /** Looks up what is new in the version. */
    data object Looking : UpdateState

    /** Waits for the decision of the user. [news] is null when GitHub did not tell what is new. */
    data class Offer(val version: AppVersion, val news: List<NewsLine>?) : UpdateState

    /** Android has to be told once that this app may install others. Goes on when the user comes back with the permission. */
    data object NeedsPermission : UpdateState

    data class Downloading(val loaded: Long, val total: Long?) : UpdateState

    data object Checking : UpdateState

    data object BackingUp : UpdateState

    /** There is no new backup, or not a complete one, and the user decides. */
    data class NoBackup(val reason: BackupGap) : UpdateState

    data object Installing : UpdateState

    /** Android asks the user whether it may. */
    data object Asking : UpdateState

    data class Failed(val problem: UpdateProblem) : UpdateState
}

enum class BackupGap { NO_FOLDER, FAILED, BOOKS_FAILED }

/**
 * Replaces the app with a newer version, step by step, and only as far as the user goes along. Everything has to be called
 * from the main thread. It lives as long as the app, because turning the phone must not begin the download again.
 */
class AppUpdater(
    private val scope: CoroutineScope,
    /** Only for this. Nothing stays in it. */
    private val folder: File,
    private val downloads: Downloads,
    private val installation: Installation,
    private val settings: SettingsStore,
    /** Makes a backup, in another folder from now on when it gets one. Null when there is no folder. */
    private val backUp: suspend (newFolder: String?) -> BackupState?,
    /** Returns when the place in the book and the time of reading are saved. */
    private val finishSaving: suspend () -> Unit,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Closed)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Whether the user sees the update. Without that nothing is installed, because the app would disappear from under their eyes. */
    val onScreen = MutableStateFlow(false)

    /** Begins with what an update has left that was interrupted, for example by an empty battery. */
    private var work: Job = scope.launch(Dispatchers.IO) { clean() }

    private sealed interface Decision {
        data object Again : Decision

        data object Without : Decision

        class Folder(val address: String) : Decision
    }

    private var decision: CompletableDeferred<Decision>? = null

    /** Shows what is new in [version]. Nothing is loaded yet. */
    fun offer(version: AppVersion) {
        if (_state.value != UpdateState.Closed) return
        _state.value = UpdateState.Looking
        begin {
            val news = try {
                newsIn(textOfRelease(downloads.text(ReleaseFiles(version).text, MAX_TEXT_BYTES)))
            } catch (e: IOException) {
                Log.w(TAG, "GitHub does not tell what is new", e)
                null
            }
            _state.value = UpdateState.Offer(version, news)
        }
    }

    /** The user has seen the offer and wants it. */
    fun start() {
        val offer = _state.value as? UpdateState.Offer ?: return
        _state.value = UpdateState.Checking
        begin {
            val problem = try {
                update(offer.version)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "The new version cannot be put in place", e)
                when (e) {
                    is TooLargeException -> UpdateProblem.TOO_LARGE
                    is NoSpaceException -> UpdateProblem.NO_SPACE
                    else -> if (_state.value is UpdateState.Downloading) UpdateProblem.DOWNLOAD else UpdateProblem.INSTALL
                }
            } finally {
                // Before the user hears about it, whatever has happened.
                withContext(NonCancellable + Dispatchers.IO) { clean() }
            }
            if (problem != null) Log.w(TAG, "No update: $problem")
            _state.value = if (problem == null) UpdateState.Closed else UpdateState.Failed(problem)
        }
    }

    /** Ends whatever is going on. The installed version stays as it is. */
    fun close() {
        work.cancel()
        _state.value = UpdateState.Closed
    }

    fun backUpAgain() = decide(Decision.Again)

    fun backUpInto(folder: String) = decide(Decision.Folder(folder))

    fun goOnWithoutBackup() = decide(Decision.Without)

    fun askAgain() = installation.askAgain()

    private fun decide(choice: Decision) {
        decision?.complete(choice)
    }

    /** One after another: the next one starts when the last one has cleaned up. */
    private fun begin(action: suspend () -> Unit) {
        val before = work
        work = scope.launch {
            withContext(NonCancellable) { before.join() }
            action()
        }
    }

    private fun clean() {
        if (folder.exists() && !folder.deleteRecursively()) Log.w(TAG, "The downloaded file cannot be deleted")
        installation.clean()
    }

    private suspend fun update(version: AppVersion): UpdateProblem? {
        if (!installation.isAllowed()) {
            _state.value = UpdateState.NeedsPermission
            onScreen.first { it && installation.isAllowed() }
        }
        _state.value = UpdateState.Downloading(0, null)
        val files = ReleaseFiles(version)
        val apk = File(folder, files.apkName)
        withContext(Dispatchers.IO) { if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot make a folder") }
        // First, because without it the rest is of no use.
        val checksum = checksumIn(downloads.text(files.checksum, MAX_CHECKSUM_BYTES), files.apkName) ?: return UpdateProblem.CHECKSUM
        downloads.file(files.apk, apk, MAX_APK_BYTES) { loaded, total ->
            // Comes from another thread, maybe even after the user has closed everything.
            _state.update { if (it is UpdateState.Downloading) UpdateState.Downloading(loaded, total) else it }
        }

        _state.value = UpdateState.Checking
        withContext(Dispatchers.IO) { if (sha256(apk) != checksum) UpdateProblem.CHECKSUM else installation.check(apk) }?.let { return it }

        backUpOrAsk()
        _state.value = UpdateState.Installing
        onScreen.first { it }
        finishSaving()
        // If Android ends the app and still does not install anything, the next start tells it.
        settings.setExpectedVersion(version.toString())
        try {
            return installation.install(apk) { _state.value = UpdateState.Asking }
        } finally {
            withContext(NonCancellable) { settings.setExpectedVersion(null) }
        }
    }

    /** Returns when there is a backup, or when the user has said that it goes without one. */
    private suspend fun backUpOrAsk() {
        var newFolder: String? = null
        while (true) {
            _state.value = UpdateState.BackingUp
            finishSaving()
            val gap = when (backUp(newFolder)) {
                BackupState.IDLE -> return
                null -> BackupGap.NO_FOLDER
                BackupState.BOOKS_FAILED -> BackupGap.BOOKS_FAILED
                BackupState.FAILED, BackupState.RUNNING -> BackupGap.FAILED
            }
            val answer = CompletableDeferred<Decision>()
            decision = answer
            _state.value = UpdateState.NoBackup(gap)
            when (val choice = answer.await()) {
                Decision.Without -> return
                Decision.Again -> newFolder = null
                is Decision.Folder -> newFolder = choice.address
            }
        }
    }

    private fun textOfRelease(answer: String): String = try {
        JSONObject(answer).getString("body")
    } catch (e: JSONException) {
        throw IOException("GitHub gave another answer", e)
    }

    private companion object {
        const val TAG = "AppUpdater"
        const val MAX_TEXT_BYTES = 1024 * 1024
        const val MAX_CHECKSUM_BYTES = 1024

        /** A release has about 40 MB. */
        const val MAX_APK_BYTES = 200L * 1024 * 1024
    }
}
