package io.github.granuch.tomesmith.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GreeterTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val directory = File(instrumentation.targetContext.cacheDir, "greeter-test-${System.nanoTime()}").apply { mkdirs() }
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val changelog = "# Changelog\n\n## [Unreleased]\n\n## [0.10.3] - 2027-01-02\n\n- The third.\n\n## [0.10.2] - 2027-01-01\n\n- The second.\n"

    @After fun close() {
        directory.deleteRecursively()
    }

    private fun open(version: String, updated: Boolean = true, action: Greeter.() -> Unit = Greeter::begin): Greeter {
        val job = Job()
        val greeter = Greeter(CoroutineScope(Dispatchers.Main + job), settings, version, updated) { changelog }
        instrumentation.runOnMainSync { greeter.action() }
        runBlocking { while (job.children.any()) job.children.toList().joinAll() }
        return greeter
    }

    private fun Greeter.lines() = (greeting.value as? Greeting.News)?.lines?.map { it.text }

    @Test fun theNewsAppearOnceAfterAnUpdate() {
        val greeter = open("0.10.2")
        assertEquals(listOf("The second."), greeter.lines())
        instrumentation.runOnMainSync { greeter.begin() }
        assertEquals("Turning the phone changes nothing", listOf("The second."), greeter.lines())
        instrumentation.runOnMainSync { greeter.close() }
        assertNull(greeter.greeting.value)
        assertNull("The next start says nothing", open("0.10.2").greeting.value)
        assertEquals(listOf("The third."), open("0.10.3").lines())
        assertNull(open("0.10.3").greeting.value)
    }

    @Test fun aFirstInstallationHasNoNews() {
        assertNull(open("0.10.2", updated = false).greeting.value)
        // Later this app came as an update too, but nobody has forgotten the first version.
        assertNull(open("0.10.2", updated = true).greeting.value)
        assertEquals(listOf("The third."), open("0.10.3", updated = true).lines())
    }

    @Test fun nothingIsSeenBeforeTheUserIsThere() {
        assertNull(open("0.10.2") { }.greeting.value)
        assertEquals(listOf("The second."), open("0.10.2").lines())
    }

    @Test fun anUpdateThatDidNotHappenIsTold() = runBlocking {
        open("0.10.2", updated = false)
        settings.setExpectedVersion("0.10.3")
        assertEquals(Greeting.NotInstalled(AppVersion.of("0.10.3")!!), open("0.10.2").greeting.value)
        assertNull("Once is enough", open("0.10.2").greeting.value)
        settings.setExpectedVersion("0.10.3")
        assertEquals("This time it worked", listOf("The third."), open("0.10.3").lines())
        assertNull(settings.expectedVersion.first())
    }

    /** The file goes into the app when it is built. */
    @Test fun theAppHasItsNewsWithIt() {
        val text = instrumentation.targetContext.assets.open("CHANGELOG.md").use { it.readBytes().decodeToString() }
        assertTrue(newsSince(text, AppVersion.of("0.10.1")!!, null).any { it is NewsLine.Point })
    }
}
