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
    private var answer = Received.ADDED
    private var server = start()

    private fun start(idleMs: Long = 60_000, silenceMs: Int = 2_000) = UploadServer(
        address = InetAddress.getByName("127.0.0.1") as Inet4Address,
        tls = null,
        gate = gate,
        page = { nonce -> "<script nonce=\"$nonce\"></script>" },
        receive = { name, _, content -> if (answer == Received.ADDED) stored += name to content.readBytes().decodeToString(); answer },
        onEvent = { events += it },
        onEnd = { ended.countDown() },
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

    private fun connect() = Socket("127.0.0.1", host.substringAfter(':').toInt()).apply { soTimeout = 10_000 }

    /** Sends exactly [text] and returns the whole answer. */
    private fun raw(text: String): String = connect().use { socket ->
        socket.getOutputStream().write(text.toByteArray())
        socket.getInputStream().readBytes().decodeToString()
    }

    private fun send(line: String, vararg headers: String, host: String = this.host, body: String? = null): String =
        raw("$line HTTP/1.1\r\nHost: $host\r\n" + headers.joinToString("") { "$it\r\n" } + (body?.let { "Content-Length: ${it.length}\r\n" } ?: "") + "\r\n" + body.orEmpty())

    private fun status(answer: String) = answer.split(' ')[1].toInt()

    private fun key() = send("POST /enter", "X-Code: ${gate.code}", body = "").substringAfter("\r\n\r\n")

    private fun put(key: String, vararg headers: String) = send("PUT /book", "X-Key: $key", *headers, body = "text of a book")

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

    @Test fun guessingEndsTheServer() {
        val key = key()
        val wrong = "%06d".format((gate.code.toInt() + 1) % 1_000_000)
        repeat(UploadGate.MAX_WRONG) { assertEquals(403, status(send("POST /enter", "X-Code: $wrong", body = ""))) }
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertEquals(UploadGate.MAX_WRONG, events.count { it is UploadEvent.WrongCode })
        assertFalse("Not even the right code helps now", gate.knows(key) || gate.enter(gate.code) != null)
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

    @Test fun silentClientsDoNotBlockTheOthers() {
        val silent = List(20) { connect() }
        // The first eight take all places, and lose them after the time of silence.
        val start = System.nanoTime()
        var reply = ""
        while (!reply.startsWith("HTTP/1.1 200") && System.nanoTime() - start < 8_000_000_000) {
            reply = try { send("GET /") } catch (e: java.io.IOException) { "" }
            if (reply.isEmpty()) Thread.sleep(100)
        }
        assertEquals(200, status(reply))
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
