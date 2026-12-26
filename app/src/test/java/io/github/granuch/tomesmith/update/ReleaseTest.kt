package io.github.granuch.tomesmith.update

import io.github.granuch.tomesmith.settings.AppVersion
import java.io.File
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val version = AppVersion.of("0.10.2")!!
    private val sum = "821b6c167c5e2788bb972e34d9d8727328311886071505f9e59d5f798e0459e3"

    /** The names that release.yml gives to the files. */
    @Test fun theFilesAreFoundWhereTheReleasePutsThem() {
        val files = ReleaseFiles(version)
        assertEquals("https://github.com/Granuch/Tomesmith/releases/download/v0.10.2/tomesmith-0.10.2.apk", files.apk)
        assertEquals("https://github.com/Granuch/Tomesmith/releases/download/v0.10.2/tomesmith-0.10.2.apk.sha256", files.checksum)
        assertEquals("https://api.github.com/repos/Granuch/Tomesmith/releases/tags/v0.10.2", files.text)
        assertEquals("tomesmith-1.0.0-beta.3.apk", ReleaseFiles(AppVersion.of("1.0.0-beta.3")!!).apkName)
        for (address in listOf(files.apk, files.checksum, files.text)) assertTrue(address, isOurs(URL(address), led = false))
    }

    @Test fun nothingElseIsLoaded() {
        val path = "/Granuch/Tomesmith/releases/download/v0.10.2/tomesmith-0.10.2.apk"
        for (address in listOf(
            "http://github.com$path", "https://github.com:8443$path", "https://me@github.com$path", "https://github.com.example.com$path", "https://example.com$path",
            "https://github.com/Somebody/Tomesmith/releases/download/v0.10.2/tomesmith-0.10.2.apk", "https://github.com/Granuch/Tomesmith/releases/download/../../../../Somebody/x.apk",
            "https://github.com/Granuch/Tomesmith/releases/download/%2e%2e/%2e%2e/%2e%2e/%2e%2e/Somebody/x.apk",
            "https://github.com/login", "https://api.github.com/user", "https://githubusercontent.com/x", "https://evilgithubusercontent.com/x",
        )) {
            assertFalse(address, isOurs(URL(address), led = false))
            assertFalse("$address, when GitHub leads there", isOurs(URL(address), led = true))
        }
        val store = URL("https://release-assets.githubusercontent.com/github-production-release-asset/1?key=2")
        assertTrue(isOurs(store, led = true))
        assertFalse("Only GitHub itself leads to its store", isOurs(store, led = false))
        assertFalse(isOurs(URL("http://release-assets.githubusercontent.com/1"), led = true))
    }

    @Test fun theChecksumBelongsToTheRightFile() {
        assertEquals(sum, checksumIn("$sum  tomesmith-0.10.2.apk\n", "tomesmith-0.10.2.apk"))
        assertEquals("As sha256sum writes it on Windows", sum, checksumIn("$sum *tomesmith-0.10.2.apk\r\n", "tomesmith-0.10.2.apk"))
        for (other in listOf("", "Not Found", sum, "$sum  tomesmith-0.10.1.apk", "${sum.dropLast(1)}  tomesmith-0.10.2.apk", "$sum  tomesmith-0.10.2.apk\n${sum.reversed()}  tomesmith-0.10.2.apk")) {
            assertNull(other, checksumIn(other, "tomesmith-0.10.2.apk"))
        }
    }

    @Test fun theChecksumIsTheUsualOne() {
        val known = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(known, sha256("abc".toByteArray()))
        val file = File.createTempFile("checksum", null)
        try {
            file.writeText("abc")
            assertEquals(known, sha256(file))
        } finally {
            file.delete()
        }
    }

    @Test fun onlyANewerVersionOfTheSameAppFromTheSameHandIsTaken() {
        val installed = AppIdentity("app", 100_199, setOf("ours"))
        assertNull(problemOf(AppIdentity("app", 100_299, setOf("ours")), installed))
        assertEquals(UpdateProblem.DAMAGED, problemOf(null, installed))
        assertEquals(UpdateProblem.OTHER_APP, problemOf(AppIdentity("app.debug", 100_299, setOf("ours")), installed))
        assertEquals("The same version", UpdateProblem.NOT_NEWER, problemOf(AppIdentity("app", 100_199, setOf("ours")), installed))
        assertEquals("An older version", UpdateProblem.NOT_NEWER, problemOf(AppIdentity("app", 100_099, setOf("ours")), installed))
        for (signers in listOf(setOf("theirs"), setOf("ours", "theirs"), emptySet())) {
            assertEquals("$signers", UpdateProblem.OTHER_SIGNATURE, problemOf(AppIdentity("app", 100_299, signers), installed))
        }
        assertEquals("Two unknown signatures are not the same one", UpdateProblem.OTHER_SIGNATURE, problemOf(AppIdentity("app", 2, emptySet()), AppIdentity("app", 1, emptySet())))
    }
}
