package io.github.granuch.tomesmith.upload

import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Speaks to the server over real connections. */
class UploadServerTest {
    private val gate = UploadGate()
    private val events = CopyOnWriteArrayList<UploadEvent>()
    private val stored = CopyOnWriteArrayList<Pair<String, String>>()
    private val ended = CountDownLatch(1)
    private val mistakes = CopyOnWriteArrayList<RuntimeException>()
    private var answer = Received.ADDED
    private var server = start()

    private fun start(idleMs: Long = 60_000, silenceMs: Int = 2_000) = UploadServer(
        address = InetAddress.getByName("127.0.0.1") as Inet4Address,
        tls = null,
        gate = gate,
        page = { nonce -> "<script nonce=\"$nonce\"></script>" },
        receive = { name, _, content -> if (name == "bug") error("A bug"); if (answer == Received.ADDED) stored += name to content.readBytes().decodeToString(); answer },
        onEvent = { events += it },
        onEnd = { ended.countDown() },
        onError = { mistakes += it },
        idleMs = idleMs,
        silenceMs = silenceMs,
    )

    @After fun close() = server.close()

    /** Where the page and the books are; the address on the screen only leads there. */
    private val host by lazy { signpost().substringAfter("Location: http://").substringBefore("/\r\n") }

    private fun signpost(line: String = "GET / HTTP/1.1") = Socket("127.0.0.1", server.address.substringAfter(':').toInt()).use { socket ->
        socket.getOutputStream().write("$line\r\nHost: whatever\r\n\r\n".toByteArray())
        socket.getInputStream().readBytes().decodeToString()
    }

    /** [from] is the address of the other device. The whole network 127 belongs to this computer. */
    private fun connect(from: String = "127.0.0.1") = Socket("127.0.0.1", host.substringAfter(':').toInt(), InetAddress.getByName(from), 0).apply { soTimeout = 10_000 }

    /** Sends exactly [text] and returns the whole answer. */
    private fun raw(text: String, from: String = "127.0.0.1"): String = connect(from).use { socket ->
        socket.getOutputStream().write(text.toByteArray())
        socket.getInputStream().readBytes().decodeToString()
    }

    private fun send(line: String, vararg headers: String, host: String = this.host, from: String = "127.0.0.1", body: String? = null): String =
        raw("$line HTTP/1.1\r\nHost: $host\r\n" + headers.joinToString("") { "$it\r\n" } + (body?.let { "Content-Length: ${it.length}\r\n" } ?: "") + "\r\n" + body.orEmpty(), from)

    private fun status(answer: String) = answer.split(' ')[1].toInt()

    private fun key() = send("POST /enter", "X-Code: ${gate.code}", body = "").substringAfter("\r\n\r\n")

    private fun put(key: String, vararg headers: String) = send("PUT /book", "X-Key: $key", *headers, body = "text of a book")

    /** The screen may be left in the moment when it appears. An error in a thread of the server closes the whole app. */
    @Test fun closingAtOnceIsNoError() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        val crashes = CopyOnWriteArrayList<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crashes += e }
        try {
            server.close()
            repeat(300) { start().close() }
            Thread.sleep(300)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        assertEquals(emptyList<Throwable>(), crashes)
    }

    @Test fun aBookArrivesWithTheCodeAndWithItsName() {
        val page = send("GET /")
        assertEquals(200, status(page))
        val nonce = Regex("nonce=\"([^\"]+)\"").find(page)!!.groupValues[1]
        assertTrue(page, "script-src 'nonce-$nonce'" in page && "frame-ancestors 'none'" in page)
        assertFalse("The page must not give the code away", gate.code in page)

        assertEquals(200, status(put(key(), "X-Name: %D0%A1%D1%82%D0%B5%D0%BF%D1%8C.fb2", "Origin: http://$host")))
        assertEquals(listOf("Степь.fb2" to "text of a book"), stored)
        assertEquals(listOf(UploadEvent.Entered("127.0.0.1"), UploadEvent.File("127.0.0.1", "Степь.fb2", Received.ADDED)), events)
    }

    @Test fun theAddressOnTheScreenOnlyPointsToTheRealOne() {
        for (line in listOf("GET / HTTP/1.1", "GET http://evil.example/ HTTP/1.1", "PUT /book HTTP/1.1")) {
            val answer = signpost(line)
            assertEquals(307, status(answer))
            assertTrue(answer, "Location: http://$host/\r\n" in answer)
        }
        assertNotEquals(server.address, host)
    }

    @Test fun nobodyGetsInWithoutTheCode() {
        assertEquals(401, status(send("PUT /book", body = "x")))
        assertEquals(401, status(put("0".repeat(32))))
        assertEquals(403, status(send("POST /enter", body = "")))
        assertEquals(0, stored.size)
    }

    private val wrong get() = "X-Code: %06d".format((gate.code.toInt() + 1) % 1_000_000)

    private fun guess(from: String, times: Int = UploadGate.MAX_WRONG_EACH) = List(times) { status(send("POST /enter", wrong, from = from, body = "")) }

    @Test fun whoeverGuessesIsLockedOutAlone() {
        assertEquals(List(5) { 403 } + 429, guess("127.0.0.2", times = 6))
        assertEquals("Not even the right code helps now", 429, status(send("POST /enter", "X-Code: ${gate.code}", from = "127.0.0.2", body = "")))
        // An empty field or half a code is not a guess.
        repeat(9) { assertEquals(403, status(send("POST /enter", "X-Code: 12", body = ""))) }
        assertEquals("The owner has another device", 200, status(put(key())))
        assertEquals(5, events.count { it is UploadEvent.WrongCode })
    }

    @Test fun manyWhoGuessEndTheServer() {
        for (i in 2..5) guess("127.0.0.$i")
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertEquals(null, gate.enter(gate.code, "127.0.0.9"))
    }

    @Test fun manyWhoGuessDoNotDisturbWhoeverIsIn() {
        val key = key()
        for (i in 2..5) guess("127.0.0.$i")
        assertEquals(429, status(send("POST /enter", "X-Code: ${gate.code}", from = "127.0.0.9", body = "")))
        assertEquals(200, status(put(key)))
        assertFalse(ended.await(300, TimeUnit.MILLISECONDS))
    }

    @Test fun aMistakeOfOurOwnDoesNotEndTheServer() {
        val key = key()
        connect().use { it.getOutputStream().write("PUT /book HTTP/1.1\r\nHost: $host\r\nX-Key: $key\r\nX-Name: bug\r\nContent-Length: 1\r\n\r\na".toByteArray()); try { it.getInputStream().readBytes() } catch (e: java.io.IOException) { } }
        assertEquals(200, status(put(key)))
        assertEquals(listOf("A bug"), mistakes.map { it.message })
    }

    @Test fun anotherWebsiteGetsNothing() {
        val key = key()
        // DNS rebinding: the name of the attacker leads to the phone.
        for (host in listOf("evil.example:8080", "127.0.0.1", "localhost:${this.host.substringAfter(':')}")) assertEquals(host, 421, status(send("GET /", host = host)))
        assertEquals(403, status(put(key, "Origin: http://evil.example")))
        assertEquals(403, status(put(key, "Origin: null")))
        // The browser asks first whether a foreign page may send the header. There is no answer that allows it.
        val preflight = send("OPTIONS /book", "Access-Control-Request-Method: PUT", "Access-Control-Request-Headers: x-key", "Access-Control-Request-Private-Network: true")
        assertEquals(405, status(preflight))
        assertFalse(preflight, preflight.contains("Access-Control-Allow", ignoreCase = true))
        assertEquals(0, stored.size)
    }

    @Test fun strangeRequestsAreRefused() {
        val key = key()
        val host = "Host: ${this.host}\r\n"
        assertEquals(404, status(send("GET /../../databases/library.db")))
        assertEquals(405, status(send("DELETE /book")))
        assertEquals(431, status(raw("GET / HTTP/1.1\r\n${host}X: ${"a".repeat(9_000)}\r\n\r\n")))
        assertEquals(400, status(raw("GET / HTTP/1.1\r\n${host}X-Key : a\r\n\r\n")))
        assertEquals(400, status(raw("nonsense\r\n\r\n")))
        val put = "PUT /book HTTP/1.1\r\n${host}X-Key: $key\r\n"
        assertEquals(411, status(raw("${put}Transfer-Encoding: chunked\r\n\r\n1\r\na\r\n0\r\n\r\n")))
        assertEquals(411, status(raw("$put\r\n")))
        for (length in listOf("-1", "+5", "1e3", "9".repeat(30))) assertEquals(length, 400, status(raw("${put}Content-Length: $length\r\n\r\n")))
        assertEquals(0, stored.size)
    }

    @Test fun aBrokenUploadIsNeverABook() {
        val key = key()
        connect().use { it.getOutputStream().write("PUT /book HTTP/1.1\r\nHost: $host\r\nX-Key: $key\r\nX-Name: a.txt\r\nContent-Length: 100\r\n\r\nonly a part".toByteArray()) }
        for (i in 1..50) if (events.size < 2) Thread.sleep(50)
        assertEquals(UploadEvent.File("127.0.0.1", "a.txt", Received.FAILED), events.last())
        assertEquals(0, stored.size)
    }

    @Test fun everyRefusalHasItsReason() {
        val key = key()
        for ((result, status) in listOf(Received.NOT_A_BOOK to 415, Received.TOO_LARGE to 413, Received.NO_SPACE to 507)) {
            answer = result
            val reply = put(key, "X-Name: a")
            assertEquals(status to result.name, status(reply) to reply.substringAfter("\r\n\r\n"))
        }
    }

    @Test fun aSilentDeviceDoesNotBlockTheOthers() {
        val port = server.address.substringAfter(':').toInt()
        val door = host.substringAfter(':').toInt()
        val silent = List(20) { Socket("127.0.0.1", if (it % 2 == 0) door else port, InetAddress.getByName("127.0.0.2"), 0) }
        Thread.sleep(200)
        val start = System.nanoTime()
        repeat(3) { assertEquals(200, status(send("GET /"))) }
        assertTrue("The others had to wait", System.nanoTime() - start < 1_500_000_000)
        silent.forEach { it.close() }
    }

    @Test fun openConnectionsDoNotKeepAForgottenServerAlive() {
        server.close()
        server = start(idleMs = 700, silenceMs = 10_000)
        val port = server.address.substringAfter(':').toInt()
        val silent = List(3) { Socket("127.0.0.1", port) }
        assertTrue(ended.await(4, TimeUnit.SECONDS))
        silent.forEach { it.close() }
    }

    /** Not over a connection: a virus scanner on the computer may repair such a request on its way. */
    @Test fun aHeaderThatComesTwiceIsRefused() {
        for (twice in listOf("Host: a\r\nHost: a", "Host: a\r\nHOST: b", "Content-Length: 1\r\ncontent-length: 2")) {
            val refused = try { readRequest("GET / HTTP/1.1\r\n$twice\r\n\r\n".byteInputStream()) { 0 }; null } catch (e: RefusedException) { e.status }
            assertEquals(twice, 400, refused)
        }
    }

    @Test fun aSlowHeadIsCutOff() {
        var time = 0L
        val slow = object : InputStream() {
            override fun read(): Int { time += 1_000; return 'a'.code }
        }
        val refused = try { readRequest(slow) { time }; null } catch (e: RefusedException) { e.status }
        assertEquals(408, refused)
        assertTrue("$time", time <= 12_000)
    }

    @Test fun aForgottenServerEnds() {
        server.close()
        server = start(idleMs = 300)
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertTrue(try { signpost(); false } catch (e: java.io.IOException) { true })
    }

    @Test fun namesAreOnlyTitles() {
        assertEquals("passwd", cleanName("..%2F..%2Fetc%2Fpasswd"))
        assertEquals("a b.fb2", cleanName("C%3A%5Cbooks%5Ca%20b.fb2"))
        assertEquals("C++.pdf", cleanName("C++.pdf"))
        assertEquals("ab", cleanName("a%00%0A%E2%80%AEb"))
        assertEquals("book", cleanName("%2F"))
        assertEquals("100%", cleanName("100%"))
        assertEquals(200, cleanName("a".repeat(500)).length)
        assertNotEquals(UploadGate().code + UploadGate().code, UploadGate().code + UploadGate().code)
    }
}
