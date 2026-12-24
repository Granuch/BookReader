package io.github.granuch.tomesmith.book

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/*
 * The structure of a PDF file, as far as it is needed to find its contents, which Android cannot tell. Objects are
 * read only when somebody asks for them, so the size of the file does not matter. What a file says is never trusted:
 * a wrong table of its objects is made anew, loops end, and the whole work stops at a deadline.
 *
 * An object is null, a Boolean, a Double, a [PdfName], a [PdfString], a List, a [PdfRef] to another one, a Map from
 * the names of a dictionary to its values, or a [PdfStream].
 */

internal data class PdfName(val name: String)

internal class PdfString(val bytes: ByteArray)

internal data class PdfRef(val number: Int)

internal class PdfStream(val dictionary: Map<*, *>, val start: Long, val length: Long, val number: Int, val generation: Int)

/** Bytes with a number each. */
internal interface PdfBytes {
    val size: Long

    /** Returns -1 outside of them. */
    operator fun get(at: Long): Int
}

internal class PdfArray(private val bytes: ByteArray) : PdfBytes {
    override val size get() = bytes.size.toLong()
    override fun get(at: Long) = if (at in 0 until size) bytes[at.toInt()].toInt() and 0xFF else -1
}

/** Reads a file in blocks and keeps the last ones, because the parts of a PDF are spread over all of it. */
internal class PdfDisk(file: File) : PdfBytes, Closeable {
    private val input = RandomAccessFile(file, "r")
    override val size = input.length()
    private val blocks = object : LinkedHashMap<Long, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = size > 48
    }
    private var current = ByteArray(0)
    private var currentNumber = -1L

    override fun get(at: Long): Int {
        if (at !in 0 until size) return -1
        val number = at / BLOCK
        if (number != currentNumber) {
            current = blocks[number] ?: ByteArray(minOf(BLOCK, size - number * BLOCK).toInt()).also {
                input.seek(number * BLOCK)
                input.readFully(it)
                blocks[number] = it
            }
            currentNumber = number
        }
        return current[(at % BLOCK).toInt()].toInt() and 0xFF
    }

    override fun close() = input.close()

    private companion object {
        const val BLOCK = 32L * 1024
    }
}

/** Reads one object after the other. [tick] is called for each and may stop everything, and [open] decrypts strings. */
internal class PdfLexer(private val bytes: PdfBytes, var at: Long, private val tick: () -> Unit, private val open: ((ByteArray) -> ByteArray)? = null) {
    /** A word that is no object, such as "endobj"; an empty one is the end of the bytes. */
    data class Word(val word: String)

    fun skipSpace() {
        while (true) {
            val byte = bytes[at]
            when {
                isSpace(byte) -> at++
                byte == '%'.code -> while (bytes[at] != -1 && bytes[at] != '\n'.code && bytes[at] != '\r'.code) at++
                else -> return
            }
        }
    }

    /** A whole number without a sign, or null when there is none. */
    fun number(): Long? {
        skipSpace()
        val start = at
        var value = 0L
        while (bytes[at] in ZERO..NINE) {
            if (at - start > 17) throw IOException("A number is too long")
            value = value * 10 + (bytes[at++] - ZERO)
        }
        return value.takeIf { at > start }
    }

    fun word(): String {
        skipSpace()
        return buildString { while (isRegular(bytes[at]) && length < 32) append(bytes[at++].toChar()) }
    }

    fun value(depth: Int = 0): Any? {
        tick()
        if (depth > MAX_DEPTH) throw IOException("Too many objects inside of each other")
        skipSpace()
        return when (val byte = bytes[at]) {
            -1 -> Word("")
            '/'.code -> name()
            '('.code -> PdfString(literal().opened())
            '['.code -> {
                at++
                array(depth)
            }
            '<'.code -> if (bytes[at + 1] == '<'.code) {
                at += 2
                dictionary(depth)
            } else {
                PdfString(hexadecimal().opened())
            }
            in ZERO..NINE, '+'.code, '-'.code, '.'.code -> numberOrReference()
            else -> if (!isRegular(byte)) {
                at++
                if (byte == '>'.code && bytes[at] == '>'.code) at++
                Word(byte.toChar().toString())
            } else when (val word = word()) {
                "true" -> true
                "false" -> false
                "null" -> null
                else -> Word(word)
            }
        }
    }

    private fun ByteArray.opened() = open?.invoke(this) ?: this

    private fun array(depth: Int): List<Any?> = buildList {
        while (true) {
            val value = value(depth + 1)
            // Also the end of the object, when the bracket is missing.
            if (value is Word) break
            add(value)
        }
    }

    private fun dictionary(depth: Int): Map<String, Any?> {
        val result = HashMap<String, Any?>()
        while (true) {
            skipSpace()
            if (bytes[at] == '>'.code) {
                at += if (bytes[at + 1] == '>'.code) 2 else 1
                return result
            }
            if (bytes[at] != '/'.code) {
                val before = at
                val stray = value(depth + 1)
                if (stray is Word && (stray.word.isEmpty() || stray.word.startsWith("end") || stray.word == "stream")) {
                    at = before
                    return result
                }
                continue
            }
            val key = name().name
            skipSpace()
            // A name without a value.
            if (bytes[at] == '>'.code) continue
            result[key] = value(depth + 1).takeIf { it !is Word }
        }
    }

    private fun name(): PdfName {
        at++
        return PdfName(buildString {
            while (isRegular(bytes[at])) {
                val byte = bytes[at++]
                val high = hex(bytes[at])
                val low = hex(bytes[at + 1])
                if (byte == '#'.code && high >= 0 && low >= 0) {
                    append((high * 16 + low).toChar())
                    at += 2
                } else {
                    append(byte.toChar())
                }
            }
        })
    }

    private fun numberOrReference(): Any {
        val start = at
        while (bytes[at] in ZERO..NINE || bytes[at] == '+'.code || bytes[at] == '-'.code || bytes[at] == '.'.code) at++
        val digits = buildString { for (i in start until minOf(at, start + 40)) append(bytes[i].toChar()) }
        val end = at
        if (isSpace(bytes[at]) && digits.length < 10 && digits.all { it in '0'..'9' }) {
            // "12 0 R" is a reference.
            while (isSpace(bytes[at])) at++
            val generation = at
            while (bytes[at] in ZERO..NINE) at++
            if (at > generation && isSpace(bytes[at])) {
                while (isSpace(bytes[at])) at++
                if (bytes[at] == 'R'.code && !isRegular(bytes[at + 1])) {
                    at++
                    return PdfRef(digits.toInt())
                }
            }
            at = end
        }
        return digits.toDoubleOrNull() ?: 0.0
    }

    private fun literal(): ByteArray {
        at++
        val result = ByteArrayOutputStream()
        var open = 1
        while (true) {
            var byte = bytes[at++]
            when (byte) {
                -1 -> return result.toByteArray()
                '('.code -> open++
                ')'.code -> if (--open == 0) return result.toByteArray()
                '\r'.code -> {
                    if (bytes[at] == '\n'.code) at++
                    byte = '\n'.code
                }
                '\\'.code -> {
                    byte = bytes[at++]
                    when (byte) {
                        'n'.code -> byte = '\n'.code
                        'r'.code -> byte = '\r'.code
                        't'.code -> byte = '\t'.code
                        'b'.code -> byte = '\b'.code
                        'f'.code -> byte = 12
                        '\n'.code -> continue
                        '\r'.code -> {
                            if (bytes[at] == '\n'.code) at++
                            continue
                        }
                        in ZERO..SEVEN -> {
                            byte -= ZERO
                            repeat(2) { if (bytes[at] in ZERO..SEVEN) byte = byte * 8 + (bytes[at++] - ZERO) }
                        }
                    }
                }
            }
            if (result.size() < MAX_STRING) result.write(byte)
        }
    }

    private fun hexadecimal(): ByteArray {
        at++
        val result = ByteArrayOutputStream()
        var high = -1
        while (true) {
            val byte = bytes[at++]
            if (byte == -1 || byte == '>'.code) break
            val digit = hex(byte)
            if (digit < 0) continue
            if (high < 0) high = digit else {
                if (result.size() < MAX_STRING) result.write(high * 16 + digit)
                high = -1
            }
        }
        // The last digit may be left out when it is 0.
        if (high >= 0) result.write(high * 16)
        return result.toByteArray()
    }

    companion object {
        private const val ZERO = '0'.code
        private const val SEVEN = '7'.code
        private const val NINE = '9'.code
        private const val MAX_DEPTH = 64
        private const val MAX_STRING = 64 * 1024

        fun isSpace(byte: Int) = byte == 32 || byte == 10 || byte == 13 || byte == 9 || byte == 12 || byte == 0

        fun isRegular(byte: Int) = byte != -1 && !isSpace(byte) && when (byte.toChar()) {
            '(', ')', '<', '>', '[', ']', '{', '}', '/', '%' -> false
            else -> true
        }

        private fun hex(byte: Int) = if (byte < 0) -1 else Character.digit(byte, 16)
    }
}

/**
 * The objects of a PDF file by their numbers. Throws [IOException] when it is hopeless, or when the work takes longer
 * than [timeout] milliseconds; see [allow]. A file with a [password] that is not the right one has no objects either.
 */
internal class PdfFile(file: File, password: String? = null, timeout: Long = 4_000) : Closeable {
    private val disk = PdfDisk(file)
    private var deadline = System.nanoTime() + timeout * 1_000_000
    private var ticks = 0

    /** Where the objects are: see [place]. */
    private var places = LongArray(1024)
    private var trailer: Map<*, *> = emptyMap<String, Any?>()
    private var crypt: PdfCrypt? = null
    private var rebuilt = false

    /** Some programs write something in front of the file and do not count it. */
    private val begin = (0L until 1024).firstOrNull { at -> HEAD.indices.all { disk[at + it] == HEAD[it].code } } ?: 0L

    private val objects = object : LinkedHashMap<Int, Any?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Int, Any?>) = size > 4_000
    }
    private val packed = object : LinkedHashMap<Int, Packed>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Int, Packed>) = size > 6
    }

    /** The objects that are being read, each of which may need another one. */
    private val loading = HashSet<Int>()

    /** Many small objects in one stream, and where each begins. */
    private class Packed(val bytes: PdfArray, val starts: Map<Int, Long>)

    /** Streams with objects that no table has named. */
    private var hidden: List<Pair<Int, Long>> = emptyList()

    val catalog: Map<*, *>

    init {
        try {
            try {
                readTables()
                decrypt(password)
            } catch (e: IOException) {
                rebuild()
                decrypt(password)
            }
            if (root()["Pages"] == null && !rebuilt) {
                rebuild()
                decrypt(password)
            }
            catalog = root()
        } catch (e: Throwable) {
            disk.close()
            throw e
        }
    }

    override fun close() = disk.close()

    /** The next questions may take [milliseconds] together. */
    fun allow(milliseconds: Long) {
        deadline = System.nanoTime() + milliseconds * 1_000_000
    }

    private fun root() = dictionary(trailer["Root"])

    fun dictionary(value: Any?): Map<*, *> = resolve(value).let { it as? Map<*, *> ?: (it as? PdfStream)?.dictionary } ?: emptyMap<String, Any?>()

    fun list(value: Any?): List<Any?> = resolve(value) as? List<Any?> ?: emptyList()

    /** Follows a reference to its object. An object that does not exist is null. */
    fun resolve(value: Any?): Any? {
        var now = value
        repeat(16) { now = (now as? PdfRef ?: return now).let { load(it.number) } }
        return null
    }

    private fun tick() {
        if (ticks++ and 0xFF == 0 && System.nanoTime() > deadline) throw PdfTimeout()
    }

    private class PdfTimeout : RuntimeException("The file takes too long")

    private fun decrypt(password: String?) {
        val encrypted = dictionary(trailer["Encrypt"])
        if (encrypted.isEmpty()) return
        val settings = encrypted.mapValues { (_, value) -> resolve(value) }
        crypt = PdfCrypt.of(settings, (list(trailer["ID"]).firstOrNull()?.let(::resolve) as? PdfString)?.bytes ?: ByteArray(0), password) { dictionary(it) }
            ?: throw PdfLocked()
        objects.clear()
        packed.clear()
    }

    private class PdfLocked : RuntimeException("The password is wrong or the protection is unknown")

    // The tables of the objects.

    private fun place(number: Int, place: Long, replace: Boolean = false) {
        if (number !in 0 until MAX_OBJECTS) return
        if (number >= places.size) places = places.copyOf(maxOf(number + 1, minOf(places.size * 2, MAX_OBJECTS)))
        // The newest table comes first.
        if (replace || places[number] == 0L) places[number] = place
    }

    private fun readTables() {
        val tail = (disk.size - 1 downTo maxOf(0, disk.size - 2048)).firstOrNull { at -> START.indices.all { disk[at + it] == START[it].code } } ?: throw IOException("The end is missing")
        val next = ArrayDeque(listOf(PdfLexer(disk, tail + START.length, ::tick).number() ?: throw IOException("The table has no place")))
        val seen = HashSet<Long>()
        while (true) {
            val at = next.removeFirstOrNull() ?: break
            if (!seen.add(at)) continue
            val table = try {
                readTable(at + begin)
            } catch (e: IOException) {
                // An old part that is missing does not matter when the newest one is there: its objects may not be needed.
                if (seen.size == 1) throw e else continue
            }
            if (trailer.isEmpty()) trailer = table
            // Newer objects of the same version are in a stream when old readers must not see them.
            (table["Prev"] as? Double)?.let { next.addFirst(it.toLong()) }
            (table["XRefStm"] as? Double)?.let { next.addFirst(it.toLong()) }
        }
    }

    /** Returns the dictionary that belongs to the table at this place. */
    private fun readTable(at: Long): Map<*, *> {
        val lexer = PdfLexer(disk, at, ::tick)
        lexer.skipSpace()
        if (disk[lexer.at] != 'x'.code) {
            val stream = readObject(at, null) as? PdfStream ?: throw IOException("There is no table")
            readTable(stream)
            return stream.dictionary
        }
        if (lexer.word() != "xref") throw IOException("There is no table")
        while (true) {
            val first = lexer.number() ?: break
            val count = lexer.number() ?: throw IOException("A table is damaged")
            for (i in 0 until count) {
                tick()
                val offset = lexer.number() ?: throw IOException("A table is damaged")
                lexer.number()
                val used = lexer.word() == "n"
                if (first + i < MAX_OBJECTS) place((first + i).toInt(), if (used && offset > 0) (offset + begin shl 2) or PLAIN else GONE)
            }
        }
        if (lexer.word() != "trailer") throw IOException("A table is damaged")
        return lexer.value() as? Map<*, *> ?: throw IOException("A table is damaged")
    }

    private fun readTable(stream: PdfStream) {
        val widths = list(stream.dictionary["W"]).map { (it as? Double)?.toInt() ?: 0 }
        if (widths.size < 3 || widths.any { it !in 0..8 } || widths.sum() == 0) throw IOException("A table is damaged")
        val data = decode(stream)
        var at = 0
        fun field(width: Int): Long = (0 until width).fold(0L) { value, _ -> (value shl 8) or (data[at++].toLong() and 0xFF) }
        val parts = list(stream.dictionary["Index"]).map { (it as? Double)?.toLong() ?: 0L }.ifEmpty { listOf(0L, Long.MAX_VALUE) }
        for ((first, count) in parts.chunked(2).filter { it.size == 2 }) {
            var i = 0L
            while (i < count && at + widths.sum() <= data.size) {
                tick()
                val type = if (widths[0] == 0) 1L else field(widths[0])
                val second = field(widths[1])
                field(widths[2])
                if (first + i in 0 until MAX_OBJECTS) {
                    place(
                        (first + i).toInt(),
                        when (type) {
                            1L -> (second + begin shl 2) or PLAIN
                            2L -> (second shl 2) or PACKED
                            else -> GONE
                        },
                    )
                }
                i++
            }
        }
    }

    /** Goes through the whole file and looks for objects, because its table is wrong or missing. */
    private fun rebuild() {
        rebuilt = true
        crypt = null
        objects.clear()
        packed.clear()
        places = LongArray(1024)
        val old = trailer
        trailer = emptyMap<String, Any?>()
        var catalog = -1
        val streams = ArrayList<Pair<Int, Long>>()
        var at = 0L
        while (at < disk.size) {
            tick()
            // Every third byte is enough to meet a word of three letters.
            val begin = when (disk[at]) {
                'o'.code -> at
                'b'.code -> at - 1
                'j'.code -> at - 2
                'a'.code -> at - 2
                'i'.code -> at - 3
                'l'.code -> at - 4
                else -> -1
            }
            at += 3
            if (begin < 0) continue
            if (isAt(begin, "obj")) {
                val (number, start) = headBefore(begin) ?: continue
                place(number, (start shl 2) or PLAIN, replace = true)
                val head = buildString { for (i in 0 until 256) disk[begin + 3 + i].let { if (it > 0) append(it.toChar()) } }.substringBefore("endobj").substringBefore("stream\n").substringBefore("stream\r")
                if ("/ObjStm" in head) streams += number to start
                if ("/Catalog" in head) catalog = number
                if ("/XRef" in head) newer((readOrNull { PdfLexer(disk, begin + 3, ::tick).value() }) as? Map<*, *>)
            } else if (isAt(begin, "trailer")) {
                newer(readOrNull { PdfLexer(disk, begin + 7, ::tick).value() } as? Map<*, *>)
            }
        }
        if (trailer["Root"] == null) trailer = if (catalog >= 0) old + ("Root" to PdfRef(catalog)) else old
        if (trailer["Root"] == null) throw IOException("This is no PDF file")
        // What is inside of them can only be told after the file has been decrypted.
        hidden = streams
    }

    private fun newer(table: Map<*, *>?) {
        if (table?.get("Root") is PdfRef) trailer = trailer + table
    }

    private fun placeHidden() {
        val streams = hidden
        hidden = emptyList()
        for ((number, start) in streams) {
            // Replaced by a newer one.
            if (places[number] != (start shl 2) or PLAIN) continue
            for (inside in readOrNull { unpack(number) }?.starts?.keys.orEmpty()) {
                val known = places.getOrElse(inside) { 0L }
                if (known and 3L != PLAIN || known shr 2 < start) place(inside, (number.toLong() shl 2) or PACKED, replace = true)
            }
        }
    }

    private fun <T> readOrNull(read: () -> T): T? = try {
        read()
    } catch (e: IOException) {
        null
    }

    private fun isAt(at: Long, word: String) = word.indices.all { disk[at + it] == word[it].code }

    /** The number of the object whose "obj" is at this place, and where it begins. */
    private fun headBefore(at: Long): Pair<Int, Long>? {
        var i = at - 1
        while (PdfLexer.isSpace(disk[i])) i--
        val generation = i
        while (disk[i] in '0'.code..'9'.code) i--
        if (i == generation || !PdfLexer.isSpace(disk[i])) return null
        while (PdfLexer.isSpace(disk[i])) i--
        val end = i
        while (disk[i] in '0'.code..'9'.code && end - i < 9) i--
        if (i == end) return null
        return (i + 1..end).fold(0) { value, k -> value * 10 + (disk[k] - '0'.code) } to i + 1
    }

    // Objects.

    private fun load(number: Int): Any? {
        if (number in objects) return objects[number]
        // It needs itself, or a chain without an end.
        if (loading.size > 32 || !loading.add(number)) return null
        try {
            if (hidden.isNotEmpty() && (crypt != null || trailer["Encrypt"] == null)) placeHidden()
            val place = places.getOrElse(number) { 0L }
            val value = try {
                when (place and 3L) {
                    PLAIN -> readObject(place shr 2, number)
                    PACKED -> unpack((place shr 2).toInt()).let { packed -> packed.starts[number]?.let { PdfLexer(packed.bytes, it, ::tick).value().takeIf { value -> value !is PdfLexer.Word } } }
                    else -> null
                }
            } catch (e: IOException) {
                // One wrong place means that the others may be wrong too.
                if (rebuilt) null else {
                    val now = crypt
                    rebuild()
                    crypt = now
                    loading.remove(number)
                    return load(number)
                }
            }
            objects[number] = value
            return value
        } finally {
            loading.remove(number)
        }
    }

    /** Throws when there is another object than the [expected] one. */
    private fun readObject(at: Long, expected: Int?): Any? {
        val head = PdfLexer(disk, at, ::tick)
        val number = head.number()?.toInt()
        val generation = head.number()?.toInt()
        // "obj" may be followed by the object without a space.
        head.skipSpace()
        if (number == null || generation == null || expected != null && number != expected || !isAt(head.at, "obj")) throw IOException("An object is not where it should be")
        val lexer = PdfLexer(disk, head.at + 3, ::tick, crypt?.strings(number, generation))
        val value = lexer.value()
        if (value is PdfLexer.Word) return null
        if (value !is Map<*, *>) return value
        lexer.skipSpace()
        if (!isAt(lexer.at, "stream")) return value
        var start = lexer.at + 6
        if (disk[start] == '\r'.code) start++
        if (disk[start] == '\n'.code) start++
        val length = (resolve(value["Length"]) as? Double)?.toLong()?.takeIf { it >= 0 && endsAt(start + it) }
        return PdfStream(value, start, length ?: lengthFrom(start), number, generation)
    }

    private fun endsAt(at: Long): Boolean = at <= disk.size && PdfLexer(disk, at, ::tick).run {
        skipSpace()
        isAt(this.at, "endstream")
    }

    private fun lengthFrom(start: Long): Long {
        var at = start
        while (at < disk.size) {
            tick()
            if (disk[at] == 'e'.code && (isAt(at, "endstream") || isAt(at, "endobj"))) return at - start
            at++
        }
        return disk.size - start
    }

    private fun unpack(number: Int): Packed = packed[number] ?: run {
        val stream = resolve(PdfRef(number)) as? PdfStream ?: throw IOException("A stream of objects is missing")
        val bytes = PdfArray(decode(stream))
        val first = (resolve(stream.dictionary["First"]) as? Double)?.toLong() ?: throw IOException("A stream of objects is damaged")
        val head = PdfLexer(bytes, 0, ::tick)
        val starts = HashMap<Int, Long>()
        while (head.at < first) {
            val inside = head.number() ?: break
            starts[inside.toInt()] = first + (head.number() ?: break)
        }
        Packed(bytes, starts).also { packed[number] = it }
    }

    /** The content of a stream. Tables and objects are never packed in another way than this one. */
    private fun decode(stream: PdfStream): ByteArray {
        if (stream.length > MAX_STREAM) throw IOException("A stream is too large")
        var data = ByteArray(stream.length.toInt()) { disk[stream.start + it].toByte() }
        if ((stream.dictionary["Type"] as? PdfName)?.name != "XRef") crypt?.let { data = it.stream(data, stream.number, stream.generation) }
        val filters = resolve(stream.dictionary["Filter"]).let { it as? List<*> ?: listOfNotNull(it) }.map { (resolve(it) as? PdfName)?.name }
        val settings = resolve(stream.dictionary["DecodeParms"] ?: stream.dictionary["DP"]).let { it as? List<*> ?: listOf(it) }
        filters.forEachIndexed { i, filter ->
            if (filter != "FlateDecode" && filter != "Fl") throw IOException("A stream is packed with $filter")
            data = unpredict(inflate(data), dictionary(settings.getOrNull(i)))
        }
        return data
    }

    private fun inflate(data: ByteArray): ByteArray {
        val result = ByteArrayOutputStream(data.size * 4)
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val buffer = ByteArray(16 * 1024)
            while (!inflater.finished()) {
                tick()
                val count = inflater.inflate(buffer)
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                result.write(buffer, 0, count)
                if (result.size() > MAX_STREAM) throw IOException("A stream is too large")
            }
        } catch (e: DataFormatException) {
            // The beginning may be all that is needed.
            if (result.size() == 0) throw IOException("A stream is damaged", e)
        } finally {
            inflater.end()
        }
        return result.toByteArray()
    }

    /** Rows of a table look like the row above, so often only the difference is written. */
    private fun unpredict(data: ByteArray, settings: Map<*, *>): ByteArray {
        fun setting(name: String, usual: Int) = (resolve(settings[name]) as? Double)?.toInt() ?: usual
        if (setting("Predictor", 1) < 10) return data
        val pixel = (setting("Colors", 1) * setting("BitsPerComponent", 8) + 7) / 8
        val row = (setting("Colors", 1).toLong() * setting("BitsPerComponent", 8) * setting("Columns", 1) + 7) / 8
        if (pixel !in 1..64 || row !in 1..100_000) throw IOException("A stream is damaged")
        val width = row.toInt()
        val result = ByteArray(data.size / (width + 1) * width)
        for (y in 0 until result.size / width) {
            val from = y * (width + 1)
            val to = y * width
            for (x in 0 until width) {
                val left = if (x >= pixel) result[to + x - pixel].toInt() and 0xFF else 0
                val above = if (y > 0) result[to + x - width].toInt() and 0xFF else 0
                val corner = if (x >= pixel && y > 0) result[to + x - width - pixel].toInt() and 0xFF else 0
                val guess = when (data[from].toInt()) {
                    1 -> left
                    2 -> above
                    3 -> (left + above) / 2
                    4 -> {
                        val base = left + above - corner
                        val (a, b, c) = Triple(kotlin.math.abs(base - left), kotlin.math.abs(base - above), kotlin.math.abs(base - corner))
                        if (a <= b && a <= c) left else if (b <= c) above else corner
                    }
                    else -> 0
                }
                result[to + x] = (data[from + 1 + x] + guess).toByte()
            }
        }
        return result
    }

    private companion object {
        const val HEAD = "%PDF-"
        const val START = "startxref"

        /** An object at a place in the file, one inside of the stream with this number, and one that was deleted: the lowest bits of [places]. */
        const val PLAIN = 1L
        const val PACKED = 2L
        const val GONE = 3L

        const val MAX_OBJECTS = 4_000_000
        const val MAX_STREAM = 16 * 1024 * 1024
    }
}
