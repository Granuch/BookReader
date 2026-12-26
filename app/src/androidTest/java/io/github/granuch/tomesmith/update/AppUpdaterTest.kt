package io.github.granuch.tomesmith.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.backup.BackupState
import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

/**
 * The whole way of an update, with GitHub played by the test. The new version is the APK of the tests themselves: a real one
 * with a real signature. Only the last step is left out here, see [InstallerTest].
 */
@RunWith(AndroidJUnit4::class)
class AppUpdaterTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val directory = File(context.cacheDir, "update-test-${System.nanoTime()}").apply { mkdirs() }
    private val folder = File(directory, "update")
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val job = Job()

    private val version = AppVersion.of("9.9.9")!!
    private val files = ReleaseFiles(version)
    private val apk = File(instrumentation.context.packageCodePath).readBytes()
    private val inside = Installer.identityOf(context, instrumentation.context.packageName)

    /** What GitHub has. Everything else is not found there. */
    private val answers = Collections.synchronizedMap(
        hashMapOf<String, () -> InputStream>(
            files.apk to { ByteArrayInputStream(apk) },
            files.checksum to { "${sha256(apk)}  ${files.apkName}\n".byteInputStream() },
            files.text to { JSONObject().put("body", "Two repairs.\n\n- One.\n\n---\n\n### Install or update").toString().byteInputStream() },
        ),
    )
    private var length = apk.size.toLong()
    private val asked = Collections.synchronizedList(ArrayList<String>())
    private val downloads = Downloads { url ->
        asked += url.toString()
        object : HttpURLConnection(url) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode() = if (url.toString() in answers) 200 else 404
            override fun getInputStream() = answers.getValue(url.toString())()
            override fun getContentLengthLong() = if (url.toString() == files.apk) length else -1
        }
    }

    /** The version of the app that the new one is compared with: older, and from the same hand. */
    private var installed = inside.copy(versionCode = inside.versionCode - 1)
    private var allowed = true
    private val steps = Collections.synchronizedList(ArrayList<String>())
    private var end: suspend (() -> Unit) -> UpdateProblem? = { null }
    private val installer = Installer(context, { installed })
    private val installation = object : Installation {
        override fun isAllowed() = allowed
        override fun check(apk: File) = installer.check(apk)
        override suspend fun install(apk: File, onQuestion: () -> Unit): UpdateProblem? {
            steps += "install " + sha256(apk) + " expecting " + settings.expectedVersion.first()
            return end(onQuestion)
        }
        override fun askAgain() = Unit
        override fun clean() = Unit
    }
    private val backups = ArrayDeque(listOf<BackupState?>(BackupState.IDLE))
    private val updater = AppUpdater(
        CoroutineScope(Dispatchers.Main + job), folder, downloads, installation, settings,
        backUp = { folder ->
            steps += "backup" + folder?.let { " into $it" }.orEmpty()
            backups.removeFirst()
        },
        finishSaving = { steps += "save" },
    )
    private val installing = "install ${sha256(apk)} expecting 9.9.9"

    @After fun close() {
        job.cancel()
        directory.deleteRecursively()
    }

    private fun main(action: AppUpdater.() -> Unit) = instrumentation.runOnMainSync { updater.action() }

    private inline fun <reified T : UpdateState> await(): T = runBlocking { withTimeout(30_000) { updater.state.first { it is T } as T } }

    private fun rest() = runBlocking { withTimeout(30_000) { while (job.children.any()) job.children.toList().joinAll() } }

    private fun begin(visible: Boolean = true) {
        main {
            onScreen.value = visible
            offer(version)
        }
        await<UpdateState.Offer>()
        main { start() }
    }

    private fun failure(): UpdateProblem {
        begin()
        val problem = await<UpdateState.Failed>().problem
        assertFalse("The file is deleted before the user hears about it", folder.exists())
        assertFalse("Nothing was handed to Android", steps.any { it.startsWith("install") })
        return problem
    }

    @Test fun aNewVersionIsInstalledAfterABackup() {
        begin()
        await<UpdateState.Closed>()
        assertEquals("The place in the book is saved before both", listOf("save", "backup", "save", installing), steps)
        rest()
        assertFalse("Nothing stays behind", folder.exists())
        assertNull(runBlocking { settings.expectedVersion.first() })
    }

    @Test fun nothingGoesOnlineBeforeATap() {
        rest()
        assertEquals(emptyList<String>(), asked)
        main { offer(version) }
        val offer = await<UpdateState.Offer>()
        assertEquals(listOf(NewsLine.Paragraph("Two repairs."), NewsLine.Point("One.")), offer.news)
        rest()
        assertEquals("Only the text until the user agrees", listOf(files.text), asked)
        main { close() }
        assertEquals(UpdateState.Closed, updater.state.value)
    }

    @Test fun anUpdateDoesNotNeedTheNews() {
        for (answer in listOf<(() -> InputStream)?>(null, { "<html>".byteInputStream() })) {
            if (answer == null) answers.remove(files.text) else answers[files.text] = answer
            main { offer(version) }
            assertNull(await<UpdateState.Offer>().news)
            main { close() }
        }
        begin()
        await<UpdateState.Closed>()
        assertEquals(installing, steps.last())
    }

    @Test fun aFileWithAnotherChecksumIsDeleted() {
        answers[files.checksum] = { "${sha256("something else".toByteArray())}  ${files.apkName}\n".byteInputStream() }
        assertEquals(UpdateProblem.CHECKSUM, failure())
    }

    @Test fun withoutAChecksumNothingIsLoaded() {
        answers[files.checksum] = { "Not a checksum".byteInputStream() }
        assertEquals(UpdateProblem.CHECKSUM, failure())
        main { close() }
        answers.remove(files.checksum)
        assertEquals(UpdateProblem.DOWNLOAD, failure())
        assertFalse(files.apk in asked)
    }

    @Test fun aFileFromAnotherHandIsDeleted() {
        // The certificate of Android itself.
        installed = installed.copy(signers = Installer.identityOf(context, "android").signers)
        assertEquals(1, installed.signers.size)
        assertEquals(UpdateProblem.OTHER_SIGNATURE, failure())
    }

    @Test fun aFileThatWasChangedAfterSigningIsDeleted() {
        val changed = apk.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        answers[files.apk] = { ByteArrayInputStream(changed) }
        assertEquals("GitHub describes another file", UpdateProblem.CHECKSUM, failure())
        main { close() }
        answers[files.checksum] = { "${sha256(changed)}  ${files.apkName}\n".byteInputStream() }
        assertEquals("The signature does not fit", UpdateProblem.DAMAGED, failure())
    }

    @Test fun anOlderVersionAndAnotherAppAreDeleted() {
        installed = inside
        assertEquals("The same version again", UpdateProblem.NOT_NEWER, failure())
        main { close() }
        installed = inside.copy(versionCode = inside.versionCode + 1)
        assertEquals("An older one", UpdateProblem.NOT_NEWER, failure())
        main { close() }
        installed = installed.copy(packageName = context.packageName, versionCode = 0)
        assertEquals(UpdateProblem.OTHER_APP, failure())
    }

    @Test fun aBrokenDownloadIsDeleted() {
        answers[files.apk] = { ByteArrayInputStream(apk, 0, apk.size / 2) }
        assertEquals("It ends too early", UpdateProblem.DOWNLOAD, failure())
        main { close() }
        answers[files.apk] = {
            object : InputStream() {
                private var left = 100_000
                override fun read(): Int = if (left-- > 0) 1 else throw IOException("The connection is gone")
            }
        }
        assertEquals("The connection breaks off", UpdateProblem.DOWNLOAD, failure())
        main { close() }
        length = 1L shl 40
        assertEquals("It is far too large", UpdateProblem.TOO_LARGE, failure())
    }

    @Test fun withoutABackupFolderTheUserDecides() {
        backups[0] = null
        begin()
        assertEquals(BackupGap.NO_FOLDER, await<UpdateState.NoBackup>().reason)
        rest(300)
        assertEquals("Nothing goes on by itself", listOf("save", "backup"), steps)
        main { close() }
        rest()
        assertEquals(listOf("save", "backup"), steps)
        assertFalse(folder.exists())

        steps.clear()
        backups += null
        begin()
        await<UpdateState.NoBackup>()
        main { goOnWithoutBackup() }
        await<UpdateState.Closed>()
        assertEquals(listOf("save", "backup", "save", installing), steps)
    }

    @Test fun aBackupThatFailsCanBeRepeated() {
        backups.clear()
        backups += listOf(BackupState.FAILED, BackupState.BOOKS_FAILED, BackupState.IDLE)
        begin()
        assertEquals(BackupGap.FAILED, await<UpdateState.NoBackup>().reason)
        main {
            backUpAgain()
            // A second tap comes too late to count for the next question.
            goOnWithoutBackup()
        }
        runBlocking { withTimeout(10_000) { updater.state.first { it == UpdateState.NoBackup(BackupGap.BOOKS_FAILED) } } }
        assertFalse(steps.any { it.startsWith("install") })
        main { backUpInto("another folder") }
        await<UpdateState.Closed>()
        assertEquals(listOf("save", "backup", "save", "backup", "save", "backup into another folder", "save", installing), steps)
    }

    @Test fun cancellingLeavesNothingBehind() {
        val begun = CountDownLatch(1)
        val go = CountDownLatch(1)
        answers[files.apk] = {
            object : InputStream() {
                override fun read(): Int = 1
                override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                    begun.countDown()
                    go.await()
                    return 10
                }
            }
        }
        begin()
        begun.await()
        assertTrue(folder.exists())
        main { close() }
        assertEquals(UpdateState.Closed, updater.state.value)
        go.countDown()
        rest()
        assertEquals("The end of the download changes nothing any more", UpdateState.Closed, updater.state.value)
        assertFalse(folder.exists())
        assertEquals(emptyList<String>(), steps)
        // And it can begin again.
        answers[files.apk] = { ByteArrayInputStream(apk) }
        begin()
        await<UpdateState.Closed>()
        assertEquals(installing, steps.last())
    }

    @Test fun theUserAllowsItFirst() {
        allowed = false
        begin()
        await<UpdateState.NeedsPermission>()
        rest(300)
        assertEquals("Nothing is loaded for nothing", listOf(files.text), asked)
        // Looked at the page of Android and came back without it.
        main { onScreen.value = false }
        main { onScreen.value = true }
        rest(300)
        assertEquals(UpdateState.NeedsPermission, updater.state.value)
        main { onScreen.value = false }
        allowed = true
        main { onScreen.value = true }
        await<UpdateState.Closed>()
        assertEquals(installing, steps.last())
    }

    @Test fun theAppDoesNotDisappearWhileNobodyLooks() {
        begin(visible = false)
        await<UpdateState.Installing>()
        rest(500)
        assertEquals(listOf("save", "backup"), steps)
        main { onScreen.value = true }
        await<UpdateState.Closed>()
        assertEquals(installing, steps.last())
    }

    @Test fun aNoToAndroidIsNoSuccess() {
        val answer = CompletableDeferred<UpdateProblem?>()
        end = { onQuestion ->
            onQuestion()
            answer.await()
        }
        begin()
        await<UpdateState.Asking>()
        assertEquals("Should the app be ended now, the next start knows about it", "9.9.9", runBlocking { settings.expectedVersion.first() })
        answer.complete(UpdateProblem.STOPPED)
        assertEquals(UpdateProblem.STOPPED, await<UpdateState.Failed>().problem)
        assertNull(runBlocking { settings.expectedVersion.first() })
        assertFalse(folder.exists())
    }

    /** The battery was empty in the middle of a download. */
    @Test fun theNextStartCleansUp() {
        rest()
        val left = File(folder, files.apkName)
        folder.mkdirs()
        left.writeText("half a file")
        val next = Job()
        AppUpdater(CoroutineScope(Dispatchers.Main + next), folder, downloads, installation, settings, { null }, { })
        runBlocking { next.children.toList().joinAll() }
        assertFalse(left.exists())
        assertEquals(emptyList<String>(), asked)
    }

    private fun rest(ms: Long) {
        Thread.sleep(ms)
        instrumentation.waitForIdleSync()
    }
}
