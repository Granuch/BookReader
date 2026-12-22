package io.github.granuch.tomesmith.upload

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.OwnBooks
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The server may live exactly as long as its screen. */
@RunWith(AndroidJUnit4::class)
class UploadViewModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "upload-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = AppDatabase.open(context, File(directory, "library.db").path)
    private val books = OwnBooks(database.library(), BookIndexer(database.library(), CoverStore(File(directory, "covers")), Fb2Parser { Xml.newPullParser() }, EpubParser()), File(directory, "own"), { true })
    private val wifi = MutableStateFlow<Inet4Address?>(InetAddress.getByName("127.0.0.1") as Inet4Address)
    private val model = UploadViewModel(wifi, { "page" }, BookReceiver(books, directory))

    @After fun close() {
        main { model.stop() }
        database.close()
        directory.deleteRecursively()
    }

    private fun main(action: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(action)

    private inline fun <reified T : UploadState> await(): T = runBlocking { withTimeout(10_000) { model.state.first { it is T } as T } }

    private fun isOpen(address: String): Boolean = try {
        Socket("127.0.0.1", address.substringAfter(':').toInt()).close()
        true
    } catch (e: IOException) {
        false
    }

    @Test fun leavingAtOnceLeavesNoServerBehind() {
        // In every moment of the start.
        for (wait in listOf(0L, 1, 3, 10, 30, 100)) {
            main { model.start() }
            Thread.sleep(wait)
            main { model.stop() }
        }
        Thread.sleep(1_500)
        for (port in listOf(8080, 8081, 8082, 8443, 8444, 8445)) assertEquals("Port $port is still open", false, isOpen(":$port"))
        main { model.start() }
        assertEquals("127.0.0.1:8080", await<UploadState.Running>().address)
    }

    @Test fun startingTwiceKeepsTheCodeAndAgainMakesANewOne() {
        main { model.start() }
        val first = await<UploadState.Running>()
        main { model.start() }
        Thread.sleep(300)
        assertEquals("The phone was only turned around", first, model.state.value)
        main { model.again() }
        val second = runBlocking { withTimeout(10_000) { model.state.first { it is UploadState.Running && it != first } } } as UploadState.Running
        assertEquals(first.address to first.fingerprint, second.address to second.fingerprint)
        assertNotEquals(first.code, second.code)
    }

    @Test fun theServerFollowsTheWifi() {
        main { model.start() }
        val running = await<UploadState.Running>()
        assertEquals(true, isOpen(running.address))
        wifi.value = null
        await<UploadState.NoWifi>()
        Thread.sleep(200)
        assertEquals(false, isOpen(running.address))
        wifi.value = InetAddress.getByName("127.0.0.1") as Inet4Address
        await<UploadState.Running>()
    }
}
