package io.github.granuch.tomesmith.update

import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.update.NewsLine.Heading
import io.github.granuch.tomesmith.update.NewsLine.Paragraph
import io.github.granuch.tomesmith.update.NewsLine.Point
import io.github.granuch.tomesmith.update.NewsLine.Version
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsTest {
    private val changelog = """
        # Changelog

        What is new. The form follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

        ## [Unreleased]

        ### Reading
        - Something that waits.

        ## [0.10.3] - 2027-01-02

        Two repairs.

        ### Fixed
        - The third.

        ## [0.10.2] - 2027-01-01

        - The second, with `code` and **weight**.

        ## [0.10.1] - 2026-12-26

        - The first.
    """.trimIndent()

    private fun news(own: String, seen: String?) = newsSince(changelog, AppVersion.of(own)!!, seen?.let(AppVersion::of))

    @Test fun theSignsOfMarkdownAreGone() {
        assertEquals(listOf(Point("The second, with code and weight.")), news("0.10.2", "0.10.1"))
        assertEquals(listOf(Paragraph("Two repairs."), Heading("Fixed"), Point("The third.")), news("0.10.3", "0.10.2"))
    }

    @Test fun howToInstallIsNoNews() {
        val release = "Two repairs.\r\n\r\n### Fixed\r\n- The third.\r\n\r\n---\r\n\r\n### Install or update\r\nDownload `tomesmith-0.10.3.apk`.\r\n<details><summary>Genuine</summary>\r\n"
        assertEquals(listOf(Paragraph("Two repairs."), Heading("Fixed"), Point("The third.")), newsIn(release))
        assertEquals(emptyList<NewsLine>(), newsIn("\n<br>\n"))
    }

    @Test fun versionsThatWereLeftOutAreToldToo() {
        assertEquals(
            listOf(Version("0.10.3"), Paragraph("Two repairs."), Heading("Fixed"), Point("The third."), Version("0.10.2"), Point("The second, with code and weight.")),
            news("0.10.3", "0.10.1"),
        )
        assertEquals("Without a known version only the newest", news("0.10.3", "0.10.2"), news("0.10.3", null))
        assertEquals("Nothing is told twice", emptyList<NewsLine>(), news("0.10.3", "0.10.3"))
        assertEquals("Windows has other ends of lines", news("0.10.3", "0.10.1"), newsSince(changelog.replace("\n", "\r\n"), AppVersion.of("0.10.3")!!, AppVersion.of("0.10.1")))
    }

    @Test fun aBuildBeforeItsReleaseTellsWhatIsWaiting() {
        assertEquals(listOf(Heading("Reading"), Point("Something that waits.")), news("0.10.4-beta.1", "0.10.3"))
        assertEquals(listOf(Heading("Reading"), Point("Something that waits.")), news("0.10.4-beta.1", null))
        assertEquals(listOf("0.10.4-beta.1", "0.10.3"), news("0.10.4-beta.1", "0.10.2").filterIsInstance<Version>().map { it.text })
    }

    /** The real file, as it goes into the app. */
    @Test fun everyReleasedVersionHasNews() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "CHANGELOG.md") }.first { it.exists() }
        val text = file.readText()
        val versions = Regex("""(?m)^## \[([\d.]+)]""").findAll(text).map { AppVersion.of(it.groupValues[1])!! }.toList()
        assertTrue(versions.size > 10)
        for (version in versions) {
            val news = newsSince(text, version, null)
            assertTrue("$version", news.any { it is Point })
            for (line in news) assertTrue("$version: ${line.text}", '`' !in line.text && "**" !in line.text && "](" !in line.text)
        }
    }
}
