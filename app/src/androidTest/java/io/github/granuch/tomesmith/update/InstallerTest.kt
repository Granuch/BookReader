package io.github.granuch.tomesmith.update

import android.content.Intent
import android.content.pm.PackageInstaller.SessionParams
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.backup.BackupState
import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The part that Android does. The new version is a copy of the installed one, which Android takes too. */
@RunWith(AndroidJUnit4::class)
class InstallerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val own = File(context.packageCodePath)
    private val directory = File(context.cacheDir, "installer-test-${System.nanoTime()}").apply { mkdirs() }
    private val activity = instrumentation.startActivitySync(Intent(context, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.Main + job)

    init {
        // What the user does on the page of Android.
        shell("appops set ${context.packageName} REQUEST_INSTALL_PACKAGES allow")
    }

    @After fun close() {
        job.cancel()
        instrumentation.runOnMainSync { activity.finish() }
        directory.deleteRecursively()
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    /** The part of Android that has the window in front. */
    private fun front() = shell("dumpsys window").lineSequence().firstOrNull { "mCurrentFocus" in it }.orEmpty()

    /** Android forgets one that is over in its own time, some moments later. */
    private fun sessions() = context.packageManager.packageInstaller.mySessions.size

    private fun asks() = "packageinstaller" in front().lowercase()

    /** The user opens the app again and taps "Show the question again". */
    private fun comeBack(installer: Installer) {
        shell("am start -W --activity-reorder-to-front -n ${context.packageName}/${ComponentActivity::class.java.name}")
        instrumentation.runOnMainSync { installer.askAgain() }
    }

    private fun waitUntil(what: String, seconds: Int = 30, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1_000
        while (!condition()) {
            if (System.currentTimeMillis() > end) fail("$what. In front: ${front()}, sessions: ${sessions()}")
            Thread.sleep(200)
        }
    }

    @Test fun theUserCanSayNoToAndroid() {
        val installer = Installer(context, userAction = SessionParams.USER_ACTION_REQUIRED)
        assertTrue(installer.isAllowed())
        var questions = 0
        val answer = scope.async { installer.install(own) { questions++ } }
        waitUntil("Android does not ask") { asks() }
        assertEquals(1, questions)
        // Leaving it is no answer yet, and the question can be shown again.
        shell("input keyevent KEYCODE_HOME")
        waitUntil("The question is still there") { !asks() }
        assertTrue("It has ended without an answer", answer.isActive)
        comeBack(installer)
        waitUntil("Android does not ask again") { asks() }
        // When Android shows its question again, it draws it a second time, and a key can still reach the first one. On a busy
        // phone the question may also only go away, without an answer. Then the user finds it in the app and answers it there.
        waitUntil("Android does not hear the no", seconds = 90) {
            if (answer.isActive) {
                if (asks()) shell("input keyevent KEYCODE_BACK") else comeBack(installer)
                Thread.sleep(2_000)
            }
            !answer.isActive
        }
        assertEquals(UpdateProblem.STOPPED, runBlocking { answer.await() })
        waitUntil("Something stays with Android") { sessions() == 0 }
    }

    @Test fun cancellingTakesTheFileBackFromAndroid() {
        val installer = Installer(context, userAction = SessionParams.USER_ACTION_REQUIRED)
        val answer = scope.async { installer.install(own) { } }
        waitUntil("Android does not ask") { asks() }
        assertEquals(1, sessions())
        answer.cancel()
        waitUntil("The file stays with Android") { sessions() == 0 }
        shell("input keyevent KEYCODE_BACK")
    }

    @Test fun androidRefusesWhatIsNoApp() {
        val file = File(directory, "text.apk").apply { writeText("This is not an app") }
        val installer = Installer(context)
        assertEquals(UpdateProblem.DAMAGED, installer.check(file))
        val answer = scope.async { installer.install(file) { } }
        assertEquals(UpdateProblem.INSTALL, runBlocking { withTimeout(60_000) { answer.await() } })
        waitUntil("Something stays with Android") { sessions() == 0 }
    }

    @Test fun whatWasNotHandedOverIsForgotten() {
        context.packageManager.packageInstaller.createSession(SessionParams(SessionParams.MODE_FULL_INSTALL))
        assertEquals(1, sessions())
        Installer(context).clean()
        waitUntil("Something stays with Android") { sessions() == 0 }
    }

    /**
     * The whole way, until Android ends the app and with it this test. So it runs alone and only when device-tests.sh asks
     * for it. The script then looks whether the app was really replaced.
     */
    @Test fun theAppReplacesItself() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("replace") == "true")
        val version = AppVersion.of("9.9.9")!!
        val files = ReleaseFiles(version)
        val downloads = Downloads { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 200
                override fun getInputStream() = when (url.toString()) {
                    files.apk -> own.inputStream()
                    files.checksum -> "${sha256(own)}  ${files.apkName}\n".byteInputStream()
                    else -> ByteArrayInputStream("{\"body\":\"- One.\"}".toByteArray())
                }
                override fun getContentLengthLong() = if (url.toString() == files.apk) own.length() else -1
            }
        }
        val installer = Installer(context, { Installer.identityOf(context).let { it.copy(versionCode = it.versionCode - 1) } })
        val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
        val updater = AppUpdater(scope, File(directory, "update"), downloads, installer, settings, { BackupState.IDLE }, { })
        instrumentation.runOnMainSync {
            updater.onScreen.value = true
            updater.offer(version)
        }
        runBlocking { withTimeout(30_000) { updater.state.first { it is UpdateState.Offer } } }
        instrumentation.runOnMainSync { updater.start() }
        val end = runBlocking { withTimeout(180_000) { updater.state.first { it is UpdateState.Failed || it is UpdateState.Closed || it is UpdateState.Asking } } }
        fail("The app is still there: $end")
    }
}
