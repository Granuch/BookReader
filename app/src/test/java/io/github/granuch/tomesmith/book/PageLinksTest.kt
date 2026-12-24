package io.github.granuch.tomesmith.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageLinksTest {
    private val chapter = PageLink(listOf(LinkArea(10f, 10f, 100f, 20f), LinkArea(10f, 22f, 60f, 32f)), page = 4)
    private val site = PageLink(listOf(LinkArea(10f, 34f, 100f, 44f)), address = "https://example.org")
    private val links = listOf(chapter, site)

    @Test fun aLinkIsFoundInEveryLineOfIt() {
        assertEquals(chapter, links.linkAt(50f, 15f, 0f))
        assertEquals(chapter, links.linkAt(50f, 30f, 0f))
        assertEquals(site, links.linkAt(50f, 40f, 0f))
        assertNull(links.linkAt(50f, 33f, 0f))
        assertNull(emptyList<PageLink>().linkAt(50f, 33f, 100f))
    }

    @Test fun aFingerBesideItTakesTheNearestOne() {
        assertEquals(chapter, links.linkAt(50f, 32.5f, 5f))
        assertEquals(site, links.linkAt(50f, 33.5f, 5f))
        assertEquals(chapter, links.linkAt(104f, 15f, 5f))
        assertNull(links.linkAt(106f, 15f, 5f))
    }

    @Test fun onlyTheWebAndMailAreAddresses() {
        assertEquals("https://example.org/a?b=c#d", webAddress(" https://example.org/a?b=c#d\n"))
        assertEquals("http://example.org", webAddress("HTTP://example.org"))
        assertEquals("mailto:somebody@example.org", webAddress("mailto:somebody@example.org"))
        for (other in listOf("", "example.org", "file:///sdcard/a.txt", "javascript:alert(1)", "intent://scan/#Intent;end", "content://a/b", "tel:112", "https:", "https:///a", "https:example.org", "mailto:")) assertNull(other, webAddress(other))
        assertNull(webAddress("https://example.org/" + "a".repeat(10_000)))
    }

    @Test fun whatCannotBeSeenIsWrittenOut() {
        assertEquals("https://example.org/a%20b", webAddress("https://example.org/a b"))
        assertEquals("https://example.org/%E2%80%AEfdp.a", webAddress("https://example.org/\u202Efdp.a"))
        assertEquals("https://example.org/%0A%00", webAddress("https://example.org/\n\u0000"))
        assertEquals("https://b\u00FCcher.example", webAddress("https://b\u00FCcher.example"))
    }
}
