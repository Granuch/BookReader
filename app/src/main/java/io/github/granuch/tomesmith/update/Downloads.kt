package io.github.granuch.tomesmith.update

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TooLargeException : IOException("The file is too large")

class NoSpaceException : IOException("There is not enough free space")

/** Loads what belongs to a release, see [isOurs], and nothing else. Nothing about the user or the phone goes along. */
class Downloads(private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) {
    /** A short text. Throws [IOException] when it is not there or longer than [limit] bytes. */
    suspend fun text(address: String, limit: Int): String = load(address) { connection ->
        val data = connection.inputStream.use { it.readNBytes(limit + 1) }
        if (data.size > limit) throw TooLargeException()
        data.decodeToString()
    }

    /**
     * Writes a file of at most [limit] bytes into [target]. [progress] hears how much of it is there and how much there will
     * be, when GitHub tells. Throws [IOException] when not everything has come; what is in [target] then is worth nothing.
     */
    suspend fun file(address: String, target: File, limit: Long, progress: (loaded: Long, total: Long?) -> Unit) = load(address) { connection ->
        val total = connection.contentLengthLong.takeIf { it >= 0 }
        if (total != null) {
            if (total > limit) throw TooLargeException()
            // Android makes a copy of its own, unpacks a part of it, and needs some air as well.
            if (checkNotNull(target.absoluteFile.parentFile).usableSpace < 3 * total) throw NoSpaceException()
        }
        var loaded = 0L
        progress(loaded, total)
        connection.inputStream.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    loaded += count
                    if (loaded > limit) throw TooLargeException()
                    output.write(buffer, 0, count)
                    progress(loaded, total)
                }
            }
        }
        if (total != null && loaded != total) throw EOFException("Only $loaded of $total bytes have come")
    }

    private suspend fun <T> load(address: String, read: CoroutineScope.(HttpURLConnection) -> T): T = try {
        coroutineScope {
            val current = AtomicReference<HttpURLConnection>()
            // Reading waits for the network and does not notice that nobody wants the file any more. Closing the connection ends it.
            val breaker = launch(Dispatchers.IO) {
                try {
                    awaitCancellation()
                } finally {
                    current.get()?.disconnect()
                }
            }
            try {
                withContext(Dispatchers.IO) { read(connect(address, current)) }
            } finally {
                breaker.cancel()
            }
        }
    } catch (e: IOException) {
        // A connection that was closed on purpose is no failure.
        currentCoroutineContext().ensureActive()
        throw e
    }

    /** Follows GitHub to the place where it keeps the file, but not to any other. */
    private fun connect(address: String, current: AtomicReference<HttpURLConnection>): HttpURLConnection {
        var url = URL(address)
        repeat(MAX_STEPS) { step ->
            // Never the whole address: the one of the store has a key in it.
            if (!isOurs(url, led = step > 0)) throw IOException("Nothing is loaded from ${url.protocol}://${url.host}")
            val connection = open(url)
            current.getAndSet(connection)?.disconnect()
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            // Otherwise Android would name the model of the phone.
            connection.setRequestProperty("User-Agent", "Tomesmith")
            // Otherwise Android asks for a packed answer and does not know its length.
            connection.setRequestProperty("Accept-Encoding", "identity")
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> return connection
                301, 302, 303, 307, 308 -> url = URL(url, connection.getHeaderField("Location") ?: throw IOException("GitHub leads nowhere"))
                else -> throw IOException("${url.host} answered $status")
            }
        }
        throw IOException("GitHub leads from one place to another")
    }

    private companion object {
        const val MAX_STEPS = 4
        const val TIMEOUT_MS = 15_000
    }
}
