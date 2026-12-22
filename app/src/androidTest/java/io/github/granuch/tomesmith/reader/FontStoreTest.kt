package io.github.granuch.tomesmith.reader

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.settings.TextFont
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FontStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "font-test-${System.nanoTime()}")
    private val source = File(context.cacheDir, "My font.ttf")
    private val fonts = FontStore(context.assets, context.contentResolver, directory)

    @After fun clean() {
        directory.deleteRecursively()
        source.delete()
    }

    @Test fun everyBuiltInFileIsThere() {
        for (font in TextFont.entries) {
            listOfNotNull(font.regular, font.bold, font.italic, font.boldItalic).forEach { name -> assertNotNull(name, fonts.open(name)?.use { it.read() }) }
        }
    }

    @Test fun anOwnFontIsCopiedAndReplaced() = runBlocking {
        val data = context.assets.open("fonts/pt_sans.ttf").readBytes()
        source.writeBytes(data)
        val first = fonts.add(Uri.fromFile(source))
        assertArrayEquals(data, fonts.open(first.file)!!.readBytes())
        Thread.sleep(5)
        val second = fonts.add(Uri.fromFile(source))
        fonts.clean(second)
        assertNull(fonts.open(first.file))
        assertNotNull(fonts.open(second.file))
    }

    @Test fun otherFilesAreRefusedAndLeaveNothing() {
        source.writeText("not a font")
        assertThrows(NotAFontException::class.java) { runBlocking { fonts.add(Uri.fromFile(source)) } }
        assertThrows(IOException::class.java) { runBlocking { fonts.add(Uri.fromFile(File(context.cacheDir, "missing.ttf"))) } }
        assertEquals(emptyList<String>(), directory.list()!!.toList())
    }

    @Test fun aBookCannotReachOtherFiles() {
        directory.mkdirs()
        source.writeText("secret")
        assertNull(fonts.open("../My font.ttf"))
        assertNull(fonts.open("own-/../../My font.ttf"))
    }
}
