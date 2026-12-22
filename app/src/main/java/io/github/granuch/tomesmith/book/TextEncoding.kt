package io.github.granuch.tomesmith.book

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** The encodings a plain text may have. [charset] is the name that Java knows. */
enum class TextEncoding(val charset: String) {
    UTF_8("UTF-8"),
    UTF_16LE("UTF-16LE"),
    UTF_16BE("UTF-16BE"),

    /** Cyrillic in Windows. */
    WINDOWS_1251("windows-1251"),

    /** Cyrillic in old Unix systems and e-mail; the Ukrainian form contains the Russian one. */
    KOI8("KOI8-U"),

    /** Cyrillic in DOS. */
    DOS("IBM866"),

    /** Western Europe. */
    WINDOWS_1252("windows-1252"),
}

private const val SAMPLE = 256 * 1024

/** Letters that make up more than half of any Russian or Ukrainian text. In a wrong encoding they turn into others. */
private const val FREQUENT = "оеаинтсрвлік"

/** A plain text does not say how it is encoded, so this looks at which reading makes sense. */
fun detectEncoding(data: ByteArray): TextEncoding {
    fun at(i: Int) = if (i < data.size) data[i].toInt() and 0xFF else -1
    if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return TextEncoding.UTF_8
    if (at(0) == 0xFF && at(1) == 0xFE) return TextEncoding.UTF_16LE
    if (at(0) == 0xFE && at(1) == 0xFF) return TextEncoding.UTF_16BE
    val sample = if (data.size <= SAMPLE) data else data.copyOf(SAMPLE)
    // Spaces, digits and line ends have a zero byte in UTF-16, and nothing has one in the other encodings.
    val zeros = IntArray(2)
    sample.forEachIndexed { i, byte -> if (byte == 0.toByte()) zeros[i % 2]++ }
    if (zeros.sum() > sample.size / 50) return if (zeros[1] >= zeros[0]) TextEncoding.UTF_16LE else TextEncoding.UTF_16BE
    if (isUtf8(sample, cut = data.size > SAMPLE)) return TextEncoding.UTF_8
    val high = sample.count { it < 0 }
    val latin = sample.count { it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code }
    // In a Western text only a few letters have accents.
    if (high < latin / 4) return TextEncoding.WINDOWS_1252
    return listOf(TextEncoding.WINDOWS_1251, TextEncoding.KOI8, TextEncoding.DOS).maxBy { encoding ->
        String(sample, Charset.forName(encoding.charset)).count { it in FREQUENT }
    }
}

/** [cut] means that the last character may be incomplete. */
private fun isUtf8(data: ByteArray, cut: Boolean): Boolean {
    var end = data.size
    if (cut) {
        while (end > 0 && data[end - 1].toInt() and 0xC0 == 0x80) end--
        if (end > 0 && data[end - 1] < 0) end--
    }
    return try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data, 0, end))
        true
    } catch (e: CharacterCodingException) {
        false
    }
}

fun decode(data: ByteArray, encoding: TextEncoding): String = String(data, Charset.forName(encoding.charset)).removePrefix("\uFEFF")
