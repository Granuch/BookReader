package io.github.granuch.tomesmith.upload

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The request is refused with [status], and nothing of it is used. */
internal class RefusedException(val status: Int, message: String) : IOException(message)

/** Names of [headers] are in small letters. */
internal class HttpRequest(val method: String, val path: String, private val headers: Map<String, String>) {
    fun header(name: String): String? = headers[name]

    /** Null when the length is not announced. */
    val length: Long? get() = headers["content-length"]?.toLong()
}

/**
 * Reads the head of a request. Only the little of HTTP that a browser needs here is understood, and
 * everything else is refused: a rule that is not there cannot be used against us.
 */
internal fun readRequest(input: InputStream, now: () -> Long): HttpRequest {
    val deadline = now() + HEAD_MS
    var left = HEAD_BYTES
    fun line(): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) throw EOFException("The connection ended in the middle of a request")
            if (--left < 0) throw RefusedException(431, "The head is too long")
            // Without this a client could send a letter every few seconds for hours.
            if (now() > deadline) throw RefusedException(408, "The head took too long")
            if (c == '\n'.code) return line.removeSuffix("\r").toString()
            line.append(c.toChar())
        }
    }
    val start = line().split(' ')
    if (start.size != 3 || !start[2].startsWith("HTTP/1.")) throw RefusedException(400, "Not a request")
    val headers = HashMap<String, String>()
    while (true) {
        val line = line()
        if (line.isEmpty()) break
        val colon = line.indexOf(':')
        // A name with a space or a continued line is a known trick to hide a header.
        if (colon <= 0 || line.take(colon).any { it <= ' ' }) throw RefusedException(400, "A header is malformed")
        if (headers.put(line.take(colon).lowercase(), line.substring(colon + 1).trim()) != null) throw RefusedException(400, "A header came twice")
    }
    if ("transfer-encoding" in headers) throw RefusedException(411, "The length has to be announced")
    val length = headers["content-length"]
    if (length != null && (length.length !in 1..15 || length.any { it !in '0'..'9' })) throw RefusedException(400, "The length is not a number")
    return HttpRequest(start[0], start[1], headers)
}

/** Exactly [left] bytes. When fewer come, reading fails, so that a half of a book never looks like a whole one. */
internal class BodyStream(private val input: InputStream, private var left: Long) : InputStream() {
    override fun read(): Int {
        if (left == 0L) return -1
        return input.read().also { if (it < 0) brokenOff() else left-- }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return -1
        val count = input.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (count < 0) brokenOff()
        left -= count
        return count
    }

    private fun brokenOff(): Nothing = throw EOFException("The upload was broken off, $left bytes are missing")
}

/** [headers] come on top of those that every answer has. The connection always ends after an answer. */
internal fun OutputStream.answer(status: Int, type: String, body: ByteArray, headers: Map<String, String> = emptyMap()) {
    val head = buildString {
        append("HTTP/1.1 ").append(status).append(' ').append(REASONS[status] ?: "Refused").append("\r\n")
        val all = mapOf(
            "Content-Type" to type, "Content-Length" to body.size.toString(), "Connection" to "close", "Cache-Control" to "no-store",
            "X-Content-Type-Options" to "nosniff", "X-Frame-Options" to "DENY", "Referrer-Policy" to "no-referrer",
        ) + headers
        for ((name, value) in all) append(name).append(": ").append(value).append("\r\n")
        append("\r\n")
    }
    write(head.toByteArray(Charsets.ISO_8859_1) + body)
    flush()
}

private const val HEAD_BYTES = 8 * 1024
private const val HEAD_MS = 10_000L

private val REASONS = mapOf(200 to "OK", 307 to "Temporary Redirect", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed", 408 to "Request Timeout", 411 to "Length Required", 413 to "Content Too Large", 415 to "Unsupported Media Type", 421 to "Misdirected Request", 429 to "Too Many Requests", 431 to "Request Header Fields Too Large", 500 to "Internal Server Error", 507 to "Insufficient Storage")
