package io.github.granuch.tomesmith.upload

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The key store and the encryption are those of the phone. */
@RunWith(AndroidJUnit4::class)
class TlsIdentityTest {
    private val alias = "test-${System.nanoTime()}"

    @After fun clean() = KeyStore.getInstance("AndroidKeyStore").run {
        load(null)
        deleteEntry(alias)
    }

    /** Does what a user does who compares the fingerprint. */
    private class Pinned(private val fingerprint: String) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) = throw CertificateException()
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) {
            val found = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded).joinToString(":") { "%02X".format(it) }
            if (found != fingerprint) throw CertificateException("Another certificate: $found")
        }
    }

    @Test fun aBookTravelsEncrypted() {
        val identity = TlsIdentity.load(alias)
        val gate = UploadGate()
        val stored = ArrayList<Int>()
        val data = ByteArray(3_000_000).also(SecureRandom()::nextBytes)
        UploadServer(InetAddress.getByName("127.0.0.1") as Inet4Address, identity.context, gate, { "page" }, { _, _, content -> stored += content.readBytes().contentHashCode(); Received.ADDED }, {}, {}).use { server ->
            val answer = Socket("127.0.0.1", server.address.substringAfter(':').toInt()).use {
                it.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray())
                it.getInputStream().readBytes().decodeToString()
            }
            val host = answer.substringAfter("Location: https://").substringBefore("/\r\n")
            val port = host.substringAfter(':').toInt()

            fun send(head: String, body: ByteArray = ByteArray(0)): String {
                val client = SSLContext.getInstance("TLS").apply { init(null, arrayOf(Pinned(identity.fingerprint)), null) }
                return (client.socketFactory.createSocket("127.0.0.1", port) as SSLSocket).use { socket ->
                    socket.getOutputStream().write("$head\r\nHost: $host\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray() + body)
                    assertTrue(socket.session.protocol, socket.session.protocol in setOf("TLSv1.2", "TLSv1.3"))
                    socket.getInputStream().readBytes().decodeToString()
                }
            }
            assertTrue(send("GET / HTTP/1.1").endsWith("page"))
            val key = send("POST /enter HTTP/1.1\r\nX-Code: ${gate.code}\r\nOrigin: https://$host").substringAfter("\r\n\r\n")
            assertTrue(send("PUT /book HTTP/1.1\r\nX-Key: $key", data).startsWith("HTTP/1.1 200"))
            assertEquals(listOf(data.contentHashCode()), stored)
            assertTrue("The plain address is another website", send("PUT /book HTTP/1.1\r\nX-Key: $key\r\nOrigin: http://$host", data).startsWith("HTTP/1.1 403"))

            // Without encryption the real door gives nothing.
            val plain = Socket("127.0.0.1", port).use {
                it.getOutputStream().write("GET / HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray())
                try { it.getInputStream().readBytes().decodeToString() } catch (e: java.io.IOException) { "" }
            }
            assertFalse(plain, "page" in plain)
        }
    }

    /** The screen is left in the middle of a book. Android forbids the main thread to send anything. */
    @Test fun theServerCanBeClosedOnTheMainThread() {
        val identity = TlsIdentity.load(alias)
        val gate = UploadGate()
        val failed = LinkedBlockingQueue<Boolean>()
        val receive = { _: String, _: Long, content: InputStream ->
            try {
                content.readBytes()
                Received.ADDED
            } catch (e: IOException) {
                failed += true
                throw e
            }
        }
        val server = UploadServer(InetAddress.getByName("127.0.0.1") as Inet4Address, identity.context, gate, { "page" }, receive, {}, {})
        val host = Socket("127.0.0.1", server.address.substringAfter(':').toInt()).use {
            it.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray())
            it.getInputStream().readBytes().decodeToString().substringAfter("https://").substringBefore("/\r\n")
        }
        val client = SSLContext.getInstance("TLS").apply { init(null, arrayOf(Pinned(identity.fingerprint)), null) }
        fun connect() = client.socketFactory.createSocket("127.0.0.1", host.substringAfter(':').toInt())
        val key = connect().use {
            it.getOutputStream().write("POST /enter HTTP/1.1\r\nHost: $host\r\nX-Code: ${gate.code}\r\nContent-Length: 0\r\n\r\n".toByteArray())
            it.getInputStream().readBytes().decodeToString().substringAfter("\r\n\r\n")
        }
        connect().use {
            it.getOutputStream().write("PUT /book HTTP/1.1\r\nHost: $host\r\nX-Key: $key\r\nContent-Length: 1000000\r\n\r\nthe beginning".toByteArray())
            Thread.sleep(300)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { server.close() }
            assertEquals("The upload has to end", true, failed.poll(5, TimeUnit.SECONDS))
        }
    }

    @Test fun thePhoneKeepsItsCertificateUntilItIsOld() {
        val first = TlsIdentity.load(alias).fingerprint
        assertEquals(first, TlsIdentity.load(alias).fingerprint)
        val later = System.currentTimeMillis() + 780 * 24 * 60 * 60_000L
        assertNotEquals(first, TlsIdentity.load(alias, later).fingerprint)
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null)
        assertNull("The key itself can never be read", key.encoded)
    }
}
