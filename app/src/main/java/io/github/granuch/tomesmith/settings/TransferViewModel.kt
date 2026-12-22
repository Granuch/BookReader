package io.github.granuch.tomesmith.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.FbReader
import io.github.granuch.tomesmith.library.ProgressTransfer
import io.github.granuch.tomesmith.library.TransferPlan
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TransferState {
    data object Idle : TransferState

    data class Searching(val done: Int, val total: Int) : TransferState

    /** Nothing is changed yet. */
    data class Found(val plan: TransferPlan) : TransferState

    data class Done(val books: Int) : TransferState

    data object Failed : TransferState
}

class TransferViewModel(private val fbReader: FbReader, private val transfer: ProgressTransfer) : ViewModel() {
    private val _state = MutableStateFlow<TransferState>(TransferState.Idle)
    val state: StateFlow<TransferState> = _state.asStateFlow()
    private var job: Job? = null

    fun search() {
        job?.cancel()
        _state.value = TransferState.Searching(0, 0)
        job = viewModelScope.launch {
            _state.value = try {
                val progress = withContext(Dispatchers.IO) { fbReader.progress() }
                TransferState.Found(transfer.prepare(progress) { done, total -> _state.value = TransferState.Searching(done, total) })
            } catch (e: IOException) {
                Log.w("TransferViewModel", "FBReader cannot be asked", e)
                TransferState.Failed
            }
        }
    }

    fun confirm() {
        val plan = (state.value as? TransferState.Found)?.plan ?: return
        job = viewModelScope.launch {
            transfer.apply(plan)
            _state.value = TransferState.Done(plan.books.size)
        }
    }

    fun close() {
        job?.cancel()
        _state.value = TransferState.Idle
    }
}
