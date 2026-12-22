package io.github.granuch.tomesmith.upload

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.BindException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** What became of a file. */
enum class Received { ADDED, NOT_A_BOOK, PROTECTED, TOO_LARGE, NO_SPACE, FAILED }

/** What happened, for the list on the screen. [from] is the address of the other device. */
sealed interface UploadEvent {
    val from: String

    data class Entered(override val from: String) : UploadEvent

    data class WrongCode(override val from: String) : UploadEvent

    data class File(override val from: String, val name: String, val result: Received) : UploadEvent
}

/**
 * Takes books from a browser in the same Wi-Fi, and does nothing else. The reasons for all the rules are in
 * the security review of stage 7; in short: whoever wants in needs the code, and a website that happens to be
 * open in the same browser must not get in either.
 *
 * [receive] stores one file and is called from one of the threads of the server. [page] gets a nonce for its
 * script and returns the page of the browser.
 */
class UploadServer(
    address: Inet4Address,
    private val gate: UploadGate,
    private val page: (nonce: String) -> String,
    private val receive: (name: String, size: Long, content: InputStream) -> Received,
    private val onEvent: (UploadEvent) -> Unit,
    /** The server has ended by itself: nobody used it, or somebody was guessing the code. */
    private val onEnd: () -> Unit,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val idleMs: Long = 10 * 60_000L,
    private val silenceMs: Int = 15_000,
) : Closeable {
    private val server = bind(address)

    /** What the user types into the browser, without `http://`. */
    val address: String = "${address.hostAddress}:${server.localPort}"

    private val places = Semaphore(MAX_CONNECTIONS)
    private val clients: MutableSet<Socket> = Collections.synchronizedSet(HashSet())
    private val files = AtomicInteger()
    private val random = SecureRandom()

    @Volatile private var lastUse = now()
    @Volatile private var closed = false

    init {
        thread(name = "upload-accept", isDaemon = true) { accept() }
    }

    override fun close() {
        closed = true
        server.close()
        synchronized(clients) { clients.toList() }.forEach { it.close() }
    }

    private fun accept() {
        // Woken up now and then to see whether anybody still needs the server.
        server.soTimeout = minOf(idleMs, 5_000L).toInt()
        while (!closed) {
            val client = try {
                server.accept()
            } catch (e: SocketTimeoutException) {
                if (now() - lastUse > idleMs && clients.isEmpty()) return end()
                continue
            } catch (e: IOException) {
                return if (closed) Unit else end()
            }
            if (!places.tryAcquire()) {
                client.close()
                continue
            }
            clients += client
            // Closed between the two lines above.
            if (closed) client.close()
            thread(name = "upload-client", isDaemon = true) {
                try {
                    client.use(::serve)
                } catch (e: IOException) {
                    // The other side is gone or was too slow. An upload that broke off is reported by itself.
                } finally {
                    clients -= client
                    places.release()
                    if (gate.isClosed) end()
                }
            }
        }
    }

    private fun end() {
        if (closed) return
        close()
        onEnd()
    }

    private fun serve(client: Socket) {
        // From the internet nobody may come in, even when the router lets them through.
        if (!client.inetAddress.isSiteLocalAddress && !client.inetAddress.isLoopbackAddress) return
        client.soTimeout = silenceMs
        val input = BufferedInputStream(client.getInputStream())
        val from = client.inetAddress.hostAddress.orEmpty()
        val output = client.getOutputStream()
        try {
            val request = readRequest(input, now)
            check(request)
            when (request.method to request.path) {
                "GET" to "/" -> {
                    val nonce = randomKey(random)
                    output.answer(200, "text/html; charset=utf-8", page(nonce).toByteArray(), mapOf("Content-Security-Policy" to policy(nonce)))
                }
                "POST" to "/enter" -> enter(request, from).let { output.answer(200, TEXT, it.toByteArray()) }
                "PUT" to "/book" -> book(request, input, from).let { output.answer(it.status, TEXT, it.name.toByteArray()) }
                else -> throw RefusedException(if (request.path in PATHS) 405 else 404, "Nothing here")
            }
        } catch (e: RefusedException) {
            output.answer(e.status, TEXT, e.message.orEmpty().toByteArray())
            finish(client, input)
        }
    }

    /** Both hold for every request, also for the page itself. */
    private fun check(request: HttpRequest) {
        if (request.header("host") != address) throw RefusedException(421, "This is not the address on the phone")
        val origin = request.header("origin")
        if (origin != null && origin != "http://$address") throw RefusedException(403, "Another website may not do this")
    }

    private fun enter(request: HttpRequest, from: String): String {
        if (gate.isClosed) throw RefusedException(429, "Too many wrong codes")
        val key = gate.enter(request.header("x-code").orEmpty())
        if (key == null) {
            onEvent(UploadEvent.WrongCode(from))
            throw RefusedException(403, "Wrong code")
        }
        lastUse = now()
        onEvent(UploadEvent.Entered(from))
        return key
    }

    private fun book(request: HttpRequest, input: InputStream, from: String): Received {
        if (!gate.knows(request.header("x-key"))) throw RefusedException(401, "The code is needed first")
        val size = request.length ?: throw RefusedException(411, "The length has to be announced")
        if (files.incrementAndGet() > MAX_FILES) throw RefusedException(429, "Too many files at once")
        lastUse = now()
        val name = cleanName(request.header("x-name").orEmpty())
        val result = try {
            receive(name, size, BodyStream(input, size))
        } catch (e: IOException) {
            onEvent(UploadEvent.File(from, name, Received.FAILED))
            throw e
        } finally {
            // A large file over a slow Wi-Fi may take longer than the time after which nobody is there.
            lastUse = now()
        }
        onEvent(UploadEvent.File(from, name, result))
        // What was refused before it was read still has to be answered.
        if (result != Received.ADDED) throw RefusedException(result.status, result.name)
        return result
    }

    /**
     * Closing at once while the browser is still sending would throw the answer away. So a little of the rest
     * is read, but not forever.
     */
    private fun finish(client: Socket, input: InputStream) {
        client.shutdownOutput()
        client.soTimeout = 1_000
        val end = now() + 3_000
        val buffer = ByteArray(64 * 1024)
        do {
            val count = input.read(buffer)
        } while (count >= 0 && now() < end)
    }

    private val Received.status: Int
        get() = when (this) {
            Received.ADDED -> 200
            Received.NOT_A_BOOK, Received.PROTECTED -> 415
            Received.TOO_LARGE -> 413
            Received.NO_SPACE -> 507
            Received.FAILED -> 500
        }

    private companion object {
        const val MAX_CONNECTIONS = 8
        const val MAX_FILES = 500
        const val TEXT = "text/plain; charset=utf-8"
        val PATHS = setOf("/", "/enter", "/book")

        fun policy(nonce: String) =
            "default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"

        /** An address that is easy to type, if it is free. */
        fun bind(address: Inet4Address): ServerSocket {
            for (port in listOf(8080, 8081, 8082, 0)) {
                try {
                    return ServerSocket().apply { bind(InetSocketAddress(address, port), 16) }
                } catch (e: BindException) {
                    if (port == 0) throw e
                }
            }
            error("Never reached")
        }
    }
}

/** Only the last part, without signs that nobody sees. It becomes a title, never a path. */
internal fun cleanName(encoded: String): String {
    val name = try {
        URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        encoded
    }
    return name.substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }.trim().take(200).ifEmpty { "book" }
}
