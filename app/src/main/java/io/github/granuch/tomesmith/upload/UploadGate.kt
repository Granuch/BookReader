package io.github.granuch.tomesmith.upload

import java.security.MessageDigest
import java.security.SecureRandom

/** 128 bits that no one can guess. */
internal fun randomKey(random: SecureRandom): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

/**
 * Decides who may send books. [code] is on the screen of the phone; whoever knows it gets a key that no one
 * can guess. A device that guesses is locked out alone, so that it cannot keep the owner away.
 */
class UploadGate(random: SecureRandom = SecureRandom()) {
    val code: String = random.nextInt(1_000_000).toString().padStart(6, '0')
    private val key: String = randomKey(random)

    /** Wrong codes by the address of the device. */
    private val wrong = HashMap<String, Int>()

    /** Whether somebody has got in. */
    @get:Synchronized var isUsed = false
        private set

    /** So many devices are guessing that it cannot be chance. Nobody new gets in any more. */
    @get:Synchronized val isClosed: Boolean get() = wrong.values.sum() >= MAX_WRONG

    @Synchronized fun isLocked(from: String): Boolean = isClosed || (wrong[from] ?: 0) >= MAX_WRONG_EACH

    /** The key for the right code, and null for a wrong one. */
    @Synchronized fun enter(entered: String, from: String): String? {
        if (isLocked(from)) return null
        if (same(entered, code)) {
            isUsed = true
            return key
        }
        wrong[from] = (wrong[from] ?: 0) + 1
        return null
    }

    fun knows(key: String?): Boolean = key != null && same(key, this.key)

    /** Takes equally long wherever the first difference is, so that the time gives nothing away. */
    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    companion object {
        const val MAX_WRONG_EACH = 5
        const val MAX_WRONG = 20
    }
}
