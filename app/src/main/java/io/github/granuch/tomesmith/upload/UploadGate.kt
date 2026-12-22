package io.github.granuch.tomesmith.upload

import java.security.MessageDigest
import java.security.SecureRandom

/** 128 bits that no one can guess. */
internal fun randomKey(random: SecureRandom): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

/**
 * Decides who may send books. [code] is on the screen of the phone; whoever knows it gets a key that no one
 * can guess. After [MAX_WRONG] wrong codes, from whomever they come, nobody gets in any more.
 */
class UploadGate(random: SecureRandom = SecureRandom()) {
    val code: String = "%06d".format(random.nextInt(1_000_000))
    private val key: String = randomKey(random)
    private var wrong = 0

    @get:Synchronized val isClosed: Boolean get() = wrong >= MAX_WRONG

    /** The key for the right code, and null for a wrong one. */
    @Synchronized fun enter(entered: String): String? {
        if (isClosed) return null
        if (same(entered, code)) return key
        wrong++
        return null
    }

    fun knows(key: String?): Boolean = key != null && !isClosed && same(key, this.key)

    /** Takes equally long wherever the first difference is, so that the time gives nothing away. */
    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    companion object {
        const val MAX_WRONG = 5
    }
}
