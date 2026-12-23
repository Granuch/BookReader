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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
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
    /** Null only in tests, for everything that has nothing to do with the encryption. */
    tls: SSLContext?,
    private val gate: UploadGate,
    private val page: (nonce: String) -> String,
    private val receive: (name: String, size: Long, content: InputStream) -> Received,
    private val onEvent: (UploadEvent) -> Unit,
    /** The server has ended by itself: nobody used it, or somebody was guessing the code. */
    private val onEnd: () -> Unit,
    /** A mistake of our own. The other connections go on. */
    private val onError: (RuntimeException) -> Unit = { throw it },
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val idleMs: Long = 10 * 60_000L,
    private val silenceMs: Int = 15_000,
) : Closeable {
    private val server = bind(address, SECURE_PORTS) { tls?.serverSocketFactory?.createServerSocket() ?: ServerSocket() }

    /** The door for an address that was typed without `https://`. It only points to the real one. */
    private val signpost = bind(address, PLAIN_PORTS) { ServerSocket() }

    /** Where the books go, as the browser names it. */
    private val host = "${address.hostAddress}:${server.localPort}"
    private val origin = (if (tls == null) "http://" else "https://") + host

    /** What the user types into the browser. */
    val address: String = "${address.hostAddress}:${signpost.localPort}"

    /** The signpost has places of its own, so that nobody can block the real door through it. */
    private val places = Semaphore(MAX_CONNECTIONS)
    private val signpostPlaces = Semaphore(MAX_CONNECTIONS_EACH)

    /** With the time by which the head of the request has to be there, or [Long.MAX_VALUE] when it is. */
    private val clients = ConcurrentHashMap<Socket, Long>()
    private val uploads = AtomicInteger()
    private val random = SecureRandom()

    @Volatile private var lastUse = now()
    @Volatile private var closed = false

    init {
        (server as? SSLServerSocket)?.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
        // Woken up now and then to look after the time. Not in their threads: whoever closes the server at once would
        // be quicker, and a closed door takes no settings.
        for (door in listOf(server, signpost)) door.soTimeout = minOf(idleMs, 1_000L).toInt()
        thread(name = "upload-accept", isDaemon = true) { accept(server, places, ::serve) }
        thread(name = "upload-signpost", isDaemon = true) { accept(signpost, signpostPlaces, ::point) }
    }

    override fun close() {
        closed = true
        server.close()
        signpost.close()
        clients.keys.forEach(::drop)
    }

    /**
     * Saying goodbye in an encrypted connection means sending something. Android forbids that on the main
     * thread, and it could take long when the other side does not listen.
     */
    private fun drop(client: Socket) {
        thread(name = "upload-drop", isDaemon = true) {
            try {
                client.close()
            } catch (e: IOException) {
                // It is gone already.
            }
        }
    }

    private fun accept(door: ServerSocket, places: Semaphore, serve: (Socket) -> Unit) {
        while (!closed) {
            // Also in the middle of the handshake, where every single byte would win new time.
            clients.forEach { (client, deadline) -> if (now() > deadline && clients.replace(client, deadline, Long.MAX_VALUE)) drop(client) }
            val client = try {
                door.accept()
            } catch (e: SocketTimeoutException) {
                // Open connections alone do not count: a stranger could keep them open forever.
                if (now() - lastUse > idleMs && uploads.get() == 0) return end()
                continue
            } catch (e: IOException) {
                return if (closed) Unit else end()
            }
            // Nobody may take all places. Nothing was said yet, so closing does not have to wait for anything.
            if (clients.keys.count { it.inetAddress == client.inetAddress && it.localPort == client.localPort } >= MAX_CONNECTIONS_EACH || !places.tryAcquire()) {
                drop(client)
                continue
            }
            clients[client] = now() + HEAD_LIMIT_MS
            // Closed between the two lines above.
            if (closed) drop(client)
            thread(name = "upload-client", isDaemon = true) {
                try {
                    client.use(serve)
                } catch (e: IOException) {
                    // The other side is gone or was too slow. An upload that broke off is reported by itself.
                } catch (e: RuntimeException) {
                    onError(e)
                } finally {
                    clients -= client
                    places.release()
                    // Whoever is in already may go on.
                    if (gate.isClosed && !gate.isUsed) end()
                }
            }
        }
    }

    private fun end() {
        synchronized(this) {
            if (closed) return
            closed = true
        }
        close()
        onEnd()
    }

    /** From the internet nobody may come in, even when the router lets them through. */
    private fun isNear(client: Socket) = client.inetAddress.isSiteLocalAddress || client.inetAddress.isLoopbackAddress

    /** Answers everybody with the same address, whatever they ask for. */
    private fun point(client: Socket) {
        if (!isNear(client)) return
        client.soTimeout = silenceMs
        val input = BufferedInputStream(client.getInputStream())
        try {
            readRequest(input, now)
            client.getOutputStream().answer(307, TEXT, ByteArray(0), mapOf("Location" to "$origin/"))
        } catch (e: RefusedException) {
            client.getOutputStream().answer(e.status, TEXT, ByteArray(0))
        }
    }

    private fun serve(client: Socket) {
        if (!isNear(client)) return
        client.soTimeout = silenceMs
        val input = BufferedInputStream(client.getInputStream())
        val from = client.inetAddress.hostAddress.orEmpty()
        val output = client.getOutputStream()
        try {
            val request = readRequest(input, now)
            clients.computeIfPresent(client) { _, _ -> Long.MAX_VALUE }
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
        if (request.header("host") != host) throw RefusedException(421, "This is not the address on the phone")
        val from = request.header("origin")
        if (from != null && from != origin) throw RefusedException(403, "Another website may not do this")
    }

    private fun enter(request: HttpRequest, from: String): String {
        if (gate.isLocked(from)) throw RefusedException(429, "Too many wrong codes")
        val entered = request.header("x-code").orEmpty()
        // An empty field is not a guess.
        if (entered.length != 6) throw RefusedException(403, "The code has six digits")
        val key = gate.enter(entered, from)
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
        lastUse = now()
        val name = cleanName(request.header("x-name").orEmpty())
        uploads.incrementAndGet()
        val result = try {
            receive(name, size, BodyStream(input, size))
        } catch (e: IOException) {
            onEvent(UploadEvent.File(from, name, Received.FAILED))
            throw e
        } finally {
            // A large file over a slow Wi-Fi may take longer than the time after which nobody is there.
            lastUse = now()
            uploads.decrementAndGet()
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
        // An encrypted connection has no half that could be closed.
        if (client !is SSLSocket) client.shutdownOutput()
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
        const val MAX_CONNECTIONS_EACH = 4
        const val TEXT = "text/plain; charset=utf-8"
        val PATHS = setOf("/", "/enter", "/book")

        fun policy(nonce: String) =
            "default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"

        /** The first one is easy to type; 0 is any that is free. */
        val PLAIN_PORTS = listOf(8080, 8081, 8082, 0)
        val SECURE_PORTS = listOf(8443, 8444, 8445, 0)

        /** For the handshake and the head together. */
        const val HEAD_LIMIT_MS = 20_000L

        fun bind(address: Inet4Address, ports: List<Int>, create: () -> ServerSocket): ServerSocket {
            for (port in ports) {
                try {
                    return create().apply { bind(InetSocketAddress(address, port), 16) }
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
