package io.github.granuch.tomesmith.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameTest {
    private fun named(title: String, author: String? = null) = NamedFile(title, author)

    @Test fun findsTheAuthorBeforeADash() {
        assertEquals(named("The Steppe", "Anton Chekhov"), readFileName("Anton Chekhov - The Steppe.epub"))
        assertEquals(named("Степь", "А. П. Чехов"), readFileName("А. П. Чехов \u2014 Степь.fb2.zip"))
        assertEquals(named("The Steppe", "Chekhov, Anton"), readFileName("Chekhov, Anton - The Steppe.txt"))
        assertEquals(named("The Steppe", "Anton Chekhov"), readFileName("Anton_Chekhov_-_The_Steppe.123456.fb2"))
        assertEquals("A story may have a dash of its own", named("One - Two", "Anton Chekhov"), readFileName("Anton Chekhov - One - Two.txt"))
    }

    @Test fun doesNotInventAnAuthor() {
        for (name in listOf("Volume 9 - The End", "The long road - a story", "Chekhov - The Steppe", "Well-known roads", "2001 - A Space Odyssey")) assertEquals(named(name), readFileName("$name.epub"))
    }

    @Test fun leavesOutWhatWebsitesAdd() {
        assertEquals(named("The Steppe"), readFileName("The_Steppe.PDF"))
        assertEquals(named("The Steppe"), readFileName("The Steppe (example.org).epub"))
        assertEquals("Not only websites use brackets", named("The Steppe (1888)"), readFileName("The Steppe (1888).epub"))
        assertEquals("Two files must not become one", named("The Steppe (1)"), readFileName("The Steppe (1).epub"))
    }

    @Test fun numbersSayNothing() {
        for (name in listOf("123456.fb2.zip", "9f86d081884c7d659a2feaa0c55ad015.epub", "_-_.txt")) assertNull(name, readFileName(name))
    }

    @Test fun knowsTheWordsOfLazyPrograms() {
        for (text in listOf("Unknown", "[Неизвестный автор]", " UNTITLED ", "", "???", "897466496f6d01493e42c5c6c5e520fa", "somebody@example.com")) assertTrue(text, isPlaceholder(text))
        for (text in listOf("The Unknown Soldier", "Без вины виноватые", "Я", "deadbeefdeadbeefdeadbeef", "1234567")) assertFalse(text, isPlaceholder(text))
    }
}
