package io.github.granuch.tomesmith.backup

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.BackupFile
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The steps of restoring a backup. Nothing is changed before the last one. */
sealed interface RestoreStep {
    data object Closed : RestoreStep

    data object Working : RestoreStep

    data class Choose(val files: List<BackupFile>) : RestoreStep

    class Confirm(val prepared: PreparedRestore) : RestoreStep

    enum class Failed : RestoreStep { FOLDER, NOT_A_BACKUP, NOT_SAVED }
}

class RestoreViewModel(private val backups: BackupManager, private val restartApp: () -> Unit) : ViewModel() {
    private val _step = MutableStateFlow<RestoreStep>(RestoreStep.Closed)
    val step: StateFlow<RestoreStep> = _step.asStateFlow()
    private var job: Job? = null

    fun begin() = work(RestoreStep.Failed.FOLDER) { RestoreStep.Choose(backups.list()) }

    fun choose(file: BackupFile) = work(RestoreStep.Failed.FOLDER) { RestoreStep.Confirm(backups.prepare(file)) }

    fun confirm(prepared: PreparedRestore) = work(RestoreStep.Failed.NOT_SAVED) {
        // A book was damaged, and the user has to know before anything is replaced.
        backups.restore(prepared)?.let { return@work RestoreStep.Confirm(it) }
        restartApp()
        RestoreStep.Working
    }

    fun close() {
        // The last step must not be interrupted, and it ends with a restart anyway.
        if (_step.value == RestoreStep.Working) return
        _step.value = RestoreStep.Closed
    }

    private fun work(failure: RestoreStep.Failed, action: suspend () -> RestoreStep) {
        if (job?.isActive == true) return
        _step.value = RestoreStep.Working
        job = viewModelScope.launch {
            _step.value = try {
                action()
            } catch (e: NotABackupException) {
                Log.w(TAG, "Not a usable backup", e)
                RestoreStep.Failed.NOT_A_BACKUP
            } catch (e: IOException) {
                Log.w(TAG, "Restoring failed", e)
                failure
            }
        }
    }

    private companion object {
        const val TAG = "RestoreViewModel"
    }
}
