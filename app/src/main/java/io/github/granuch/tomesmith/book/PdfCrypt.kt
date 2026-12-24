package io.github.granuch.tomesmith.book

import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Decrypts what a PDF file says about itself. Many files that open without a password are encrypted as well, with an
 * empty one, only to say that they must not be printed or changed.
 */
internal class PdfCrypt private constructor(private val key: ByteArray, private val streams: Method, private val strings: Method) {
    private enum class Method { NONE, RC4, AES, AES_256 }

    fun strings(number: Int, generation: Int): (ByteArray) -> ByteArray = { open(it, strings, number, generation) }

    fun stream(data: ByteArray, number: Int, generation: Int): ByteArray = open(data, streams, number, generation)

    private fun open(data: ByteArray, method: Method, number: Int, generation: Int): ByteArray {
        if (method == Method.NONE) return data
        if (method == Method.AES_256) return aes(key, data)
        // Every object has its own key.
        val mix = MessageDigest.getInstance("MD5").apply {
            update(key)
            update(byteArrayOf(number.toByte(), (number shr 8).toByte(), (number shr 16).toByte(), generation.toByte(), (generation shr 8).toByte()))
            if (method == Method.AES) update("sAlT".toByteArray())
        }.digest().copyOf(minOf(key.size + 5, 16))
        return if (method == Method.AES) aes(mix, data) else rc4(mix, data)
    }

    companion object {
        /** Returns null when the [password] is wrong or the kind of the protection is unknown. [dictionary] follows references. */
        fun of(settings: Map<*, *>, id: ByteArray, password: String?, dictionary: (Any?) -> Map<*, *>): PdfCrypt? {
            fun number(name: String, usual: Int) = (settings[name] as? Double)?.toLong()?.toInt() ?: usual
            fun bytes(name: String) = (settings[name] as? PdfString)?.bytes
            val version = number("V", 0)
            val revision = number("R", 0)
            if ((settings["Filter"] as? PdfName)?.name != "Standard" || version !in listOf(1, 2, 4, 5) || revision !in 2..6) return null
            fun method(name: String): Method? {
                if (version < 4) return Method.RC4
                val filter = (settings[name] as? PdfName)?.name ?: "Identity"
                if (filter == "Identity") return Method.NONE
                return when ((dictionary(dictionary(settings["CF"])[filter])["CFM"] as? PdfName)?.name) {
                    "None" -> Method.NONE
                    "V2" -> Method.RC4
                    "AESV2" -> Method.AES
                    "AESV3" -> Method.AES_256
                    else -> null
                }
            }
            val streams = method("StmF") ?: return null
            val strings = method("StrF") ?: return null
            val owner = bytes("O") ?: return null
            val user = bytes("U") ?: return null
            val typed = password.orEmpty()
            val key = if (revision >= 5) {
                newKey(typed.toByteArray().let { it.copyOf(minOf(it.size, 127)) }, owner, user, bytes("OE"), bytes("UE"), revision)
            } else {
                val length = when (version) { 1 -> 5; 4 -> 16; else -> (number("Length", 40) / 8).coerceIn(5, 16) }
                val rights = number("P", 0)
                val files = OldKey(owner, user, rights, id, revision, length, plainMetadata = version == 4 && settings["EncryptMetadata"] == false)
                // Old files have Latin letters of one byte.
                listOf(typed.toByteArray(Charsets.ISO_8859_1), typed.toByteArray()).firstNotNullOfOrNull(files::find)
            }
            return key?.let { PdfCrypt(it, streams, strings) }
        }

        private class OldKey(val owner: ByteArray, val user: ByteArray, val rights: Int, val id: ByteArray, val revision: Int, val length: Int, val plainMetadata: Boolean) {
            /** The key for the password of the reader or for the one of the owner. */
            fun find(password: ByteArray): ByteArray? {
                if (owner.size < 32 || user.size < 16) return null
                return keyFor(password) ?: keyFor(readerPassword(password))
            }

            private fun full(password: ByteArray) = (password + PADDING).copyOf(32)

            private fun keyFor(password: ByteArray): ByteArray? {
                var key = md5(full(password), owner.copyOf(32), ByteArray(4) { (rights shr 8 * it).toByte() }, id, if (plainMetadata) ByteArray(4) { -1 } else ByteArray(0)).copyOf(length)
                if (revision >= 3) repeat(50) { key = md5(key).copyOf(length) }
                val proof = if (revision == 2) rc4(key, PADDING) else (0..19).fold(md5(PADDING, id)) { data, i -> rc4(key.mixed(i), data) }
                return key.takeIf { proof.indices.all { proof[it] == user.getOrNull(it) } }
            }

            private fun readerPassword(password: ByteArray): ByteArray {
                var key = md5(full(password))
                if (revision >= 3) repeat(50) { key = md5(key) }
                key = key.copyOf(length)
                return if (revision == 2) rc4(key, owner.copyOf(32)) else (19 downTo 0).fold(owner.copyOf(32)) { data, i -> rc4(key.mixed(i), data) }
            }

            private fun ByteArray.mixed(i: Int) = ByteArray(size) { (this[it].toInt() xor i).toByte() }
        }

        private fun newKey(password: ByteArray, owner: ByteArray, user: ByteArray, ownerKey: ByteArray?, userKey: ByteArray?, revision: Int): ByteArray? {
            if (owner.size < 48 || user.size < 48) return null
            fun find(proof: ByteArray, packed: ByteArray?, more: ByteArray): ByteArray? {
                if (packed == null || packed.size < 32) return null
                if (!hash(password, proof.copyOfRange(32, 40), more, revision).contentEquals(proof.copyOf(32))) return null
                return cipher(Cipher.DECRYPT_MODE, hash(password, proof.copyOfRange(40, 48), more, revision), ByteArray(16)).doFinal(packed, 0, 32)
            }
            return find(user, userKey, ByteArray(0)) ?: find(owner, ownerKey, user.copyOf(48))
        }

        /** ISO 32000-2, algorithm 2.B. */
        private fun hash(password: ByteArray, salt: ByteArray, more: ByteArray, revision: Int): ByteArray {
            var key = MessageDigest.getInstance("SHA-256").digest(password + salt + more)
            if (revision < 6) return key
            var round = 0
            while (true) {
                val once = password + key + more
                val many = ByteArray(once.size * 64) { once[it % once.size] }
                val data = cipher(Cipher.ENCRYPT_MODE, key.copyOf(16), key.copyOfRange(16, 32)).doFinal(many)
                val kind = data.take(16).sumOf { it.toInt() and 0xFF } % 3
                key = MessageDigest.getInstance(arrayOf("SHA-256", "SHA-384", "SHA-512")[kind]).digest(data)
                round++
                if (round >= 64 && (data.last().toInt() and 0xFF) <= round - 32) return key.copyOf(32)
            }
        }

        private fun md5(vararg data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").apply { data.forEach(::update) }.digest()

        private fun cipher(mode: Int, key: ByteArray, start: ByteArray): Cipher =
            Cipher.getInstance("AES/CBC/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(start)) }

        /** The first 16 bytes start the chain, and the last byte says how many at the end do not count. */
        private fun aes(key: ByteArray, data: ByteArray): ByteArray {
            val length = (data.size - 16) / 16 * 16
            if (length <= 0) return ByteArray(0)
            val plain = try {
                cipher(Cipher.DECRYPT_MODE, key, data.copyOf(16)).doFinal(data, 16, length)
            } catch (e: GeneralSecurityException) {
                return ByteArray(0)
            }
            val unused = plain.last().toInt()
            return if (unused in 1..16) plain.copyOf(plain.size - unused) else plain
        }

        private fun rc4(key: ByteArray, data: ByteArray): ByteArray {
            val state = IntArray(256) { it }
            var j = 0
            for (i in 0..255) {
                j = (j + state[i] + key[i % key.size]) and 0xFF
                state[i] = state[j].also { state[j] = state[i] }
            }
            var i = 0
            j = 0
            return ByteArray(data.size) {
                i = (i + 1) and 0xFF
                j = (j + state[i]) and 0xFF
                state[i] = state[j].also { state[j] = state[i] }
                (data[it].toInt() xor state[(state[i] + state[j]) and 0xFF]).toByte()
            }
        }

        /** Fills up short passwords. */
        private val PADDING = intArrayOf(
            0x28, 0xBF, 0x4E, 0x5E, 0x4E, 0x75, 0x8A, 0x41, 0x64, 0x00, 0x4E, 0x56, 0xFF, 0xFA, 0x01, 0x08,
            0x2E, 0x2E, 0x00, 0xB6, 0xD0, 0x68, 0x3E, 0x80, 0x2F, 0x0C, 0xA9, 0xFE, 0x64, 0x53, 0x69, 0x7A,
        ).map { it.toByte() }.toByteArray()
    }
}
