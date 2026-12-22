package io.github.granuch.tomesmith.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The newest release is found here, for the app and for a browser. */
const val LATEST_RELEASE = "https://github.com/Granuch/Tomesmith/releases/latest"

/** A version like 1.2.3 or 1.2.3-beta.4 in its order; a beta comes before the version it leads to. */
data class AppVersion(val major: Int, val minor: Int, val patch: Int, val beta: Int?) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch }, { it.beta ?: Int.MAX_VALUE })

    override fun toString() = "$major.$minor.$patch" + if (beta == null) "" else "-beta.$beta"

    companion object {
        private val FORM = Regex("""(\d{1,4})\.(\d{1,4})\.(\d{1,4})(?:-beta\.(\d{1,4}))?""")

        /** Null when [text] is something else. Test builds add "-debug" to theirs. */
        fun of(text: String): AppVersion? = FORM.matchEntire(text.removeSuffix("-debug"))?.destructured
            ?.let { (major, minor, patch, beta) -> AppVersion(major.toInt(), minor.toInt(), patch.toInt(), beta.toIntOrNull()) }

        /** The version in the address to which [LATEST_RELEASE] leads. */
        fun ofRelease(address: String?): AppVersion? {
            val before = LATEST_RELEASE.removeSuffix("latest") + "tag/v"
            return if (address == null || !address.startsWith(before)) null else of(address.removePrefix(before))
        }
    }
}

/**
 * Asks GitHub which release is the newest. It is the only connection that the app opens by itself, and only
 * when the user taps the button. Nothing about the user or the phone goes along.
 */
fun latestRelease(): AppVersion {
    val connection = URL(LATEST_RELEASE).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "HEAD"
        // The answer is where it leads to, so nobody has to go there.
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        // Otherwise Android would name the model of the phone.
        connection.setRequestProperty("User-Agent", "Tomesmith")
        return AppVersion.ofRelease(connection.getHeaderField("Location")) ?: throw IOException("GitHub gave another answer: ${connection.responseCode}")
    } finally {
        connection.disconnect()
    }
}

sealed interface VersionState {
    data object Unknown : VersionState

    data object Checking : VersionState

    data object Newest : VersionState

    data class Newer(val version: AppVersion) : VersionState

    /** A build that is tried before its release. */
    data object Ahead : VersionState

    data object Failed : VersionState
}

/** [installed] is the version of this app, as Android knows it. */
class VersionViewModel(private val installed: String, private val latest: () -> AppVersion = ::latestRelease) : ViewModel() {
    private val _state = MutableStateFlow<VersionState>(VersionState.Unknown)
    val state: StateFlow<VersionState> = _state.asStateFlow()

    fun check() {
        if (_state.value == VersionState.Checking) return
        _state.value = VersionState.Checking
        viewModelScope.launch {
            _state.value = try {
                compare(withContext(Dispatchers.IO) { latest() })
            } catch (e: IOException) {
                Log.w("VersionViewModel", "The newest version is not known", e)
                VersionState.Failed
            }
        }
    }

    private fun compare(newest: AppVersion): VersionState {
        val own = AppVersion.of(installed) ?: return VersionState.Newer(newest)
        return when {
            newest > own -> VersionState.Newer(newest)
            newest < own -> VersionState.Ahead
            else -> VersionState.Newest
        }
    }
}
