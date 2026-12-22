package io.github.granuch.tomesmith.data

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Asks another app through Android, so it also proves that the manifest allows it. */
@RunWith(AndroidJUnit4::class)
class FbReaderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun readsTheProgressFromTheOtherApp() {
        assertTrue(FbReader.isInstalled(context.packageManager))
        context.contentResolver.call(Uri.parse("content://${FbReader.AUTHORITY}"), "set", "aa 4 297 1000\nbb 1 1 2000", null)
        assertEquals(listOf(ForeignProgress("aa", 4, 297, 1000), ForeignProgress("bb", 1, 1, 2000)), FbReader.open(context.contentResolver).progress())
        context.contentResolver.call(Uri.parse("content://${FbReader.AUTHORITY}"), "set", "", null)
        assertEquals(emptyList<ForeignProgress>(), FbReader.open(context.contentResolver).progress())
    }

    @Test fun anAnswerWithAnErrorIsAFailure() {
        assertThrows(IOException::class.java) { FbReader.query(context.contentResolver).ask("something_else", "") }
    }
}
