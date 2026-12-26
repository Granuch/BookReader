package io.github.granuch.tomesmith.update

import io.github.granuch.tomesmith.settings.AppVersion
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsTest {
    private class Answer(val status: Int = 200, val body: InputStream = ByteArrayInputStream(ByteArray(0)), val length: Long = -1, val location: String? = null)

    private class Connection(url: URL, private val answer: Answer) : HttpURLConnection(url) {
        val sent = HashMap<String, String>()
        var closed = false

        override fun connect() = Unit
        override fun disconnect() {
            closed = true
            answer.body.close()
        }
        override fun usingProxy() = false
        override fun setRequestProperty(key: String, value: String) {
            sent[key] = value
        }
        override fun getResponseCode() = answer.status
        override fun getInputStream() = answer.body
        override fun getContentLengthLong() = answer.length
        override fun getHeaderField(name: String) = answer.location.takeIf { name == "Location" }
    }

    private val files = ReleaseFiles(AppVersion.of("0.10.2")!!)
    private val store = "https://release-assets.githubusercontent.com/file?key=secret"
    private val target = File.createTempFile("download", null)
    private val answers = HashMap<String, Answer>()
    private val asked = ArrayList<Connection>()
    private val downloads = Downloads { url -> Connection(url, answers[url.toString()] ?: Answer(404)).also { asked += it } }
    private val content = ByteArray(200_000) { (it * 7).toByte() }

    @After fun delete() {
        target.delete()
    }

    private fun serve(body: InputStream = ByteArrayInputStream(content), length: Long = content.size.toLong()) {
        answers[files.apk] = Answer(302, location = store)
        answers[store] = Answer(body = body, length = length)
    }

    private fun load(limit: Long = 1_000_000): List<Pair<Long, Long?>> {
        val progress = ArrayList<Pair<Long, Long?>>()
        runBlocking { downloads.file(files.apk, target, limit) { loaded, total -> progress += loaded to total } }
        return progress
    }

    private fun failure(action: suspend () -> Unit): IOException = assertThrows(IOException::class.java) { runBlocking { action() } }

    @Test fun theFileComesFromWhereGitHubLeads() {
        serve()
        val progress = load()
        assertArrayEquals(content, target.readBytes())
        assertEquals(0L to 200_000L, progress.first())
        assertEquals(200_000L to 200_000L, progress.last())
        assertEquals(progress.map { it.first }.sorted(), progress.map { it.first })
        assertTrue("Every connection is closed", asked.size == 2 && asked.all { it.closed })
    }

    @Test fun nothingAboutThePhoneIsSent() {
        serve()
        load()
        for (connection in asked) assertEquals(mapOf("User-Agent" to "Tomesmith", "Accept-Encoding" to "identity"), connection.sent)
    }

    @Test fun nobodyLeadsItAway() {
        for (place in listOf("http://release-assets.githubusercontent.com/file", "https://example.com/tomesmith-0.10.2.apk", "https://github.com/Somebody/Tomesmith/releases/download/v0.10.2/tomesmith-0.10.2.apk")) {
            asked.clear()
            answers[files.apk] = Answer(302, location = place)
            answers[place] = Answer(body = ByteArrayInputStream(content), length = content.size.toLong())
            failure { downloads.file(files.apk, target, 1_000_000) { _, _ -> } }
            assertEquals("Nobody was asked at $place", listOf(files.apk), asked.map { it.url.toString() })
        }
        asked.clear()
        answers[files.apk] = Answer(302, location = files.apk)
        failure { downloads.file(files.apk, target, 1_000_000) { _, _ -> } }
        assertTrue("It does not go round in circles", asked.size < 10)
    }

    @Test fun theKeyOfTheStoreIsNotInTheMessage() {
        answers[files.apk] = Answer(302, location = store)
        answers[store] = Answer(403)
        assertEquals("release-assets.githubusercontent.com answered 403", failure { downloads.file(files.apk, target, 1_000_000) { _, _ -> } }.message)
    }

    @Test fun halfAFileIsAFailure() {
        serve(ByteArrayInputStream(content, 0, 120_000))
        failure { load() }
        serve(object : InputStream() {
            private var left = 100_000
            override fun read(): Int = if (left-- > 0) 1 else throw IOException("The connection is gone")
        })
        failure { load() }
    }

    @Test fun aHugeFileIsNotLoaded() {
        serve(length = 1_000_001)
        assertTrue(failure { load() } is TooLargeException)
        assertEquals("Not even begun", 0L, target.length())
        // An answer that does not tell its length, and never ends.
        serve(object : InputStream() {
            override fun read() = 1
        }, length = -1)
        assertTrue(failure { load(limit = 300_000) } is TooLargeException)
        assertTrue(target.length() <= 300_000)
    }

    @Test fun aFileThatHasNoRoomIsNotLoaded() {
        serve(length = Long.MAX_VALUE / 8)
        assertTrue(failure { load(limit = Long.MAX_VALUE) } is NoSpaceException)
    }

    @Test fun aTextHasALimitToo() {
        answers[files.checksum] = Answer(body = ByteArrayInputStream("12345".toByteArray()))
        assertEquals("12345", runBlocking { downloads.text(files.checksum, 5) })
        answers[files.checksum] = Answer(body = ByteArrayInputStream("123456".toByteArray()))
        assertTrue(failure { downloads.text(files.checksum, 5) } is TooLargeException)
        assertEquals("github.com answered 404", failure { downloads.text(files.apk, 5) }.message)
    }

    /** The network may be silent for a long time, and nobody waits for it who has tapped "Cancel". */
    @Test fun cancellingEndsAConnectionThatSaysNothing() = runBlocking {
        val waiting = CountDownLatch(1)
        val closed = CountDownLatch(1)
        serve(object : InputStream() {
            override fun read(): Int {
                waiting.countDown()
                closed.await(30, TimeUnit.SECONDS)
                throw IOException("Closed")
            }
            override fun close() = closed.countDown()
        })
        val loading = launch(Dispatchers.Default) { downloads.file(files.apk, target, 1_000_000) { _, _ -> } }
        assertTrue(async(Dispatchers.IO) { waiting.await(10, TimeUnit.SECONDS) }.await())
        withTimeout(10_000) { loading.cancelAndJoin() }
    }
}
