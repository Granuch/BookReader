package io.github.granuch.tomesmith.update

import io.github.granuch.tomesmith.settings.AppVersion
import java.io.File
import java.net.URL
import java.security.MessageDigest

private const val REPOSITORY = "Granuch/Tomesmith"

/** The files of a release on GitHub, named the way release.yml does it, and the address of its text. */
class ReleaseFiles(version: AppVersion) {
    val apkName = "tomesmith-$version.apk"
    val apk = "https://github.com/$REPOSITORY/releases/download/v$version/$apkName"
    val checksum = "$apk.sha256"
    val text = "https://api.github.com/repos/$REPOSITORY/releases/tags/v$version"
}

/**
 * Whether something may be loaded from this [address]: only encrypted, and only the releases of this repository. GitHub
 * keeps the files somewhere else and leads there, so with [led] its own store counts too.
 */
internal fun isOurs(address: URL, led: Boolean): Boolean {
    if (address.protocol != "https" || address.userInfo != null || address.port !in setOf(-1, 443)) return false
    val host = address.host.lowercase()
    // No way around through a folder above, also not in a hidden form.
    val plain = ".." !in address.path && '%' !in address.path
    return when (host) {
        "github.com" -> plain && address.path.startsWith("/$REPOSITORY/releases/download/")
        "api.github.com" -> plain && address.path.startsWith("/repos/$REPOSITORY/releases/tags/")
        else -> led && host.endsWith(".githubusercontent.com")
    }
}

private val CHECKSUM_LINE = Regex("""([0-9a-f]{64}) [ *](.+)""")

/** The SHA-256 of the file [name] in the [text] that `sha256sum` has written, or null when it is not there. */
internal fun checksumIn(text: String, name: String): String? =
    text.lineSequence().mapNotNull { CHECKSUM_LINE.matchEntire(it.trimEnd()) }.map { it.destructured }.filter { (_, file) -> file == name }.map { (sum) -> sum }.toSet().singleOrNull()

internal fun sha256(data: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(data))

/** Reads the file again from the storage, so that what was written wrongly is noticed too. */
internal fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return hex(digest.digest())
}

private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

/** What Android knows about an app: an installed one, or one in an APK. [signers] are the SHA-256 of its certificates. */
data class AppIdentity(val packageName: String, val versionCode: Long, val signers: Set<String>)

/** Why [found], the app in the downloaded file, must not replace the [installed] one. Null when it may. */
internal fun problemOf(found: AppIdentity?, installed: AppIdentity): UpdateProblem? = when {
    found == null -> UpdateProblem.DAMAGED
    found.packageName != installed.packageName -> UpdateProblem.OTHER_APP
    found.signers.isEmpty() || found.signers != installed.signers -> UpdateProblem.OTHER_SIGNATURE
    found.versionCode <= installed.versionCode -> UpdateProblem.NOT_NEWER
    else -> null
}

/** Why an update has ended without a new version. The installed one is as it was every time. */
enum class UpdateProblem {
    /** There was no answer, or not a whole one. */
    DOWNLOAD,
    TOO_LARGE,
    NO_SPACE,

    /** The file is not the one that its .sha256 file describes. */
    CHECKSUM,

    /** Android cannot read the file, or its signature does not fit its content. */
    DAMAGED,
    OTHER_APP,
    OTHER_SIGNATURE,
    NOT_NEWER,

    /** The user has said no to Android. */
    STOPPED,

    /** Something on the phone forbids it, for example a rule of its owner or Play Protect. */
    BLOCKED,

    /** Android refused for another reason. */
    INSTALL,
}
