package io.github.granuch.tomesmith.upload

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.net.Inet4Address
import java.security.GeneralSecurityException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UploadState {
    data object NoWifi : UploadState

    data class Running(val address: String, val code: String, val fingerprint: String) : UploadState

    /** [guessed] when it was stopped because of wrong codes, otherwise nobody used it. */
    data class Ended(val guessed: Boolean) : UploadState

    data object Failed : UploadState
}

/** Runs the server exactly as long as its screen is visible. */
class UploadViewModel(private val wifi: Flow<Inet4Address?>, private val page: (nonce: String) -> String, private val receiver: BookReceiver) : ViewModel() {
    private val _state = MutableStateFlow<UploadState>(UploadState.NoWifi)
    val state: StateFlow<UploadState> = _state.asStateFlow()

    private val _events = MutableStateFlow(emptyList<UploadEvent>())

    /** The newest comes first. They stay when the server is started again. */
    val events: StateFlow<List<UploadEvent>> = _events.asStateFlow()

    private var server: UploadServer? = null
    private var job: Job? = null

    fun start() {
        stop()
        job = viewModelScope.launch {
            // Another Wi-Fi has another address, and gets another code as well.
            wifi.collect { address ->
                server?.close()
                server = null
                _state.value = if (address == null) UploadState.NoWifi else open(address)
            }
        }
    }

    private suspend fun open(address: Inet4Address): UploadState {
        val gate = UploadGate()
        return try {
            val (opened, fingerprint) = withContext(Dispatchers.IO) {
                val tls = TlsIdentity.load()
                UploadServer(address, tls.context, gate, page, receiver::receive, onEvent = ::add, onEnd = { ended(gate) }) to tls.fingerprint
            }
            server = opened
            UploadState.Running(opened.address, gate.code, fingerprint)
        } catch (e: IOException) {
            failed(e)
        } catch (e: GeneralSecurityException) {
            // Never without encryption instead.
            failed(e)
        }
    }

    private fun failed(reason: Exception): UploadState {
        Log.e("UploadViewModel", "The server cannot be started", reason)
        return UploadState.Failed
    }

    private fun add(event: UploadEvent) = _events.update { (listOf(event) + it).take(200) }

    private fun ended(gate: UploadGate) {
        viewModelScope.launch {
            // A new server may be running already.
            if ((_state.value as? UploadState.Running)?.code == gate.code) _state.value = UploadState.Ended(gate.isClosed)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        server?.close()
        server = null
    }

    override fun onCleared() = stop()
}
