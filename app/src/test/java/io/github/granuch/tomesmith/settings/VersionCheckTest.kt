package io.github.granuch.tomesmith.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VersionCheckTest {
    @Test fun versionsHaveTheirOrder() {
        val order = listOf("0.2.0", "0.3.0-beta.2", "0.3.0-beta.10", "0.3.0", "0.3.1", "0.10.0-beta.1", "0.10.0", "1.0.0")
        assertEquals(order, order.shuffled().map { AppVersion.of(it)!! }.sorted().map { it.toString() })
        assertEquals(0, AppVersion.of("0.3.0")!!.compareTo(AppVersion.of("0.3.0-debug")!!))
    }

    @Test fun onlyOurOwnReleaseCounts() {
        val ours = "https://github.com/Granuch/Tomesmith/releases/tag/v0.3.0"
        assertEquals("0.3.0", AppVersion.ofRelease(ours).toString())
        for (other in listOf(
            null, "", "https://github.com/login", "https://github.com/Granuch/Tomesmith/releases", "https://github.com/Granuch/Tomesmith/releases/tag/v1",
            "$ours/../x", "https://example.com/?$ours", "https://github.com/Somebody/Tomesmith/releases/tag/v9.9.9", "https://github.com/Granuch/Tomesmith/releases/tag/v99999999999.0.0",
        )) assertNull(other, AppVersion.ofRelease(other))
    }
}
