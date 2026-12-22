package io.github.granuch.tomesmith.book

import io.github.granuch.tomesmith.book.ContentBuilder.Block
import io.github.granuch.tomesmith.book.ContentBuilder.Style
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.Base64
import java.util.zip.ZipInputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/** Reads FB2 files, plain or packed into a ZIP archive. */
class Fb2Parser(private val newPullParser: () -> XmlPullParser) {

    fun metadata(file: File): BookMetadata = read(file) { MetadataReader(it).read() }

    /** Passes every picture to [onImage] and returns the text. */
    fun content(file: File, onImage: (id: String, data: ByteArray) -> Unit): BookContent =
        read(file) { ContentReader(it, onImage).read() }

    private fun <T> read(file: File, block: (XmlPullParser) -> T): T = try {
        open(file).use { block(parser(it)) }
    } catch (e: XmlPullParserException) {
        // Many FB2 files are not valid XML. Let a tolerant parser repair the text, then read it again.
        try {
            block(parser(ByteArrayInputStream(repair(file))))
        } catch (second: XmlPullParserException) {
            throw BookException(BookError.DAMAGED, "Not a readable FB2 file", second)
        }
    }

    private fun parser(input: InputStream): XmlPullParser = newPullParser().apply { setInput(input, null) }

    private fun repair(file: File): ByteArray {
        val document = open(file).use { Jsoup.parse(it, null, "", Parser.xmlParser()) }
        document.outputSettings()
            .syntax(Document.OutputSettings.Syntax.xml)
            .escapeMode(Entities.EscapeMode.xhtml)
            .prettyPrint(false)
            .charset(Charsets.UTF_8)
        val root = document.children().firstOrNull { it.tagName().local() == "FictionBook" }
            ?: throw BookException(BookError.DAMAGED, "Not an FB2 file")
        return root.outerHtml().toByteArray()
    }

    private fun open(file: File): InputStream {
        val input = file.inputStream().buffered()
        input.mark(4)
        val zipped = input.read() == 'P'.code && input.read() == 'K'.code
        input.reset()
        if (!zipped) return LimitedInputStream(input, MAX_BOOK_BYTES)
        val zip = ZipInputStream(input)
        while (true) {
            val entry = zip.nextEntry ?: break
            if (!entry.isDirectory && entry.name.endsWith(".fb2", ignoreCase = true)) return LimitedInputStream(zip, MAX_BOOK_BYTES)
        }
        zip.close()
        throw BookException(BookError.DAMAGED, "The archive has no FB2 file")
    }
}

private fun String.local() = substringAfter(':')

private fun XmlPullParser.attribute(name: String): String? =
    (0 until attributeCount).firstOrNull { getAttributeName(it).local() == name }?.let { getAttributeValue(it) }

private fun XmlPullParser.reference(): String? = attribute("href")?.removePrefix("#")?.takeIf { it.isNotEmpty() }

/** Returns all text inside the current element and moves to its end tag. */
private fun XmlPullParser.elementText(): String {
    val text = StringBuilder()
    val end = depth
    while (next() != XmlPullParser.END_DOCUMENT) {
        when (eventType) {
            XmlPullParser.TEXT -> text.append(text())
            XmlPullParser.END_TAG -> if (depth == end) break else if (name.local() in PARAGRAPHS) text.append('\n')
        }
    }
    return text.toString().trim()
}

private fun XmlPullParser.text(): String = getText().orEmpty()

private val PARAGRAPHS = setOf("p", "v", "subtitle", "empty-line")

private fun decodeImage(text: String): ByteArray = try {
    Base64.getMimeDecoder().decode(text)
} catch (e: IllegalArgumentException) {
    ByteArray(0)
}

private class MetadataReader(private val xml: XmlPullParser) {
    private var title: String? = null
    private val authors = ArrayList<Author>()
    private val genres = ArrayList<String>()
    private var series: SeriesRef? = null
    private var language: String? = null
    private var annotation: String? = null
    private var coverId: String? = null
    private var cover: ByteArray? = null
    private var identifier: String? = null
    private var isBook = false

    /** The cover was not marked, so the first picture before the text has to do. */
    private var guessed = false
    private var textLength = 0

    fun read(): BookMetadata {
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.TEXT) textLength += xml.text().trim().length
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.name.local()) {
                "FictionBook" -> isBook = true
                "title-info" -> titleInfo()
                "document-info" -> documentInfo()
                "image" -> if (coverId == null && textLength < 1_500) {
                    coverId = xml.reference()
                    guessed = coverId != null
                }
                "binary" -> if (coverId != null && xml.attribute("id") == coverId) {
                    cover = decodeImage(xml.elementText()).takeIf { it.isNotEmpty() }
                    break
                }
            }
        }
        if (!isBook) throw BookException(BookError.DAMAGED, "Not an FB2 file")
        return BookMetadata(title, authors, series, genres, language, annotation, cover, identifierOf(identifier), guessed)
    }

    private fun documentInfo() {
        val end = xml.depth
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) return
            if (xml.eventType != XmlPullParser.START_TAG) continue
            if (xml.name.local() == "id") identifier = xml.elementText() else xml.elementText()
        }
    }

    private fun titleInfo() {
        val end = xml.depth
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) return
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.name.local()) {
                "book-title" -> title = collapse(xml.elementText()).ifEmpty { null }
                "author" -> author()?.let { authors += it }
                "genre" -> collapse(xml.elementText()).let { if (it.isNotEmpty()) genres += it }
                "lang" -> language = collapse(xml.elementText()).ifEmpty { null }
                "annotation" -> annotation = xml.elementText().ifEmpty { null }
                "coverpage" -> Unit
                "image" -> if (coverId == null) coverId = xml.reference()
                "sequence" -> if (series == null) {
                    val name = collapse(xml.attribute("name").orEmpty())
                    if (name.isNotEmpty()) series = SeriesRef(name, xml.attribute("number")?.trim()?.toDoubleOrNull())
                }
                // The translator has the same child elements as the author.
                else -> xml.elementText()
            }
        }
    }

    private fun author(): Author? {
        val fields = HashMap<String, String>()
        val end = xml.depth
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) break
            if (xml.eventType == XmlPullParser.START_TAG) fields[xml.name.local()] = collapse(xml.elementText())
        }
        val last = fields["last-name"].orEmpty()
        val given = listOf(fields["first-name"].orEmpty(), fields["middle-name"].orEmpty()).filter { it.isNotEmpty() }.joinToString(" ")
        val name = listOf(given, last).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { fields["nickname"].orEmpty() }
        if (name.isEmpty()) return null
        return Author(name, if (last.isNotEmpty() && given.isNotEmpty()) "$last, $given" else name)
    }
}

private class ContentReader(private val xml: XmlPullParser, private val onImage: (String, ByteArray) -> Unit) {
    private val out = ContentBuilder()
    private val notes = LinkedHashMap<String, String>()
    private var language: String? = null

    fun read(): BookContent {
        var bodies = 0
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.name.local()) {
                "lang" -> if (language == null) language = collapse(xml.elementText()).ifEmpty { null }
                "body" -> {
                    val name = xml.attribute("name")?.lowercase()
                    if (bodies++ > 0 && (name == "notes" || name == "comments" || name == "footnotes")) noteBody() else section(0)
                }
                "binary" -> xml.attribute("id")?.let { id ->
                    val data = decodeImage(xml.elementText())
                    if (data.isNotEmpty()) onImage(id, data)
                }
            }
        }
        return out.build(notes, language)
    }

    /** Reads a body or a section up to its end tag. */
    private fun section(depth: Int) {
        val end = xml.depth
        out.startSection()
        xml.attribute("id")?.let(out::anchor)
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) break
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.name.local()) {
                "section" -> section(depth + 1)
                "title" -> title(depth)
                else -> block(Block.PARAGRAPH)
            }
        }
        out.endBlock()
    }

    private fun title(depth: Int) {
        val lines = ArrayList<String>()
        val end = xml.depth
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) break
            if (xml.eventType == XmlPullParser.START_TAG && xml.name.local() == "p") lines += collapse(xml.elementText())
        }
        val text = lines.filter { it.isNotEmpty() }
        if (text.isEmpty()) return
        // The title of the whole book is not a chapter of its own.
        if (depth > 0) out.markChapter(text.joinToString(". "), depth - 1)
        text.forEach { out.startBlock(Block.TITLE); out.text(it); out.endBlock() }
    }

    /** Reads one block-level element; [kind] is what its paragraphs become. */
    private fun block(kind: Block) {
        xml.attribute("id")?.let {
            out.endBlock()
            out.anchor(it)
        }
        when (xml.name.local()) {
            "p" -> paragraph(kind)
            "v" -> paragraph(Block.VERSE)
            "subtitle" -> paragraph(Block.SUBTITLE)
            "text-author", "date" -> paragraph(Block.SIGNATURE)
            "empty-line" -> out.gap()
            "image" -> xml.reference()?.let { out.image(it) }
            "cite", "epigraph", "annotation" -> children(Block.QUOTE)
            "poem", "stanza" -> { children(Block.VERSE); out.gap() }
            "title" -> children(Block.SUBTITLE)
            "tr" -> paragraph(Block.PARAGRAPH)
            else -> children(kind)
        }
    }

    private fun children(kind: Block) {
        val end = xml.depth
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) return
            if (xml.eventType == XmlPullParser.START_TAG) block(kind)
        }
    }

    private fun paragraph(kind: Block) {
        val end = xml.depth
        out.startBlock(kind)
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            when (xml.eventType) {
                XmlPullParser.TEXT -> out.text(xml.text())
                XmlPullParser.START_TAG -> when (val name = xml.name.local()) {
                    "image" -> xml.reference()?.let { out.image(it) }
                    "a" -> link()
                    "td", "th" -> out.text(" ")
                    else -> STYLES[name]?.let { out.startStyle(it) }
                }
                XmlPullParser.END_TAG -> {
                    if (xml.depth == end) break
                    if (xml.name.local() in STYLES) out.endStyle()
                }
            }
        }
        out.endBlock()
    }

    private fun link() {
        val target = xml.reference()
        val external = target == null || "://" in target
        val note = xml.attribute("type") == "note"
        val label = collapse(xml.elementText())
        if (external || label.isEmpty()) return out.text(label)
        out.startLink(target, raised = note || isNoteLabel(label))
        out.text(label)
        out.endStyle()
    }

    private fun noteBody() {
        val end = xml.depth
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) return
            if (xml.eventType != XmlPullParser.START_TAG || xml.name.local() != "section") continue
            val id = xml.attribute("id") ?: continue
            notes[id] = note()
        }
    }

    /** The text of a note without its title, which only repeats the number. */
    private fun note(): String {
        val lines = ArrayList<String>()
        val end = xml.depth
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == end) break
            if (xml.eventType != XmlPullParser.START_TAG) continue
            val text = when (xml.name.local()) {
                "title" -> { xml.elementText(); "" }
                "p", "v", "subtitle", "text-author" -> collapse(xml.elementText())
                else -> ""
            }
            if (text.isNotEmpty()) lines += text
        }
        return lines.joinToString("\n")
    }

    private companion object {
        val STYLES = mapOf(
            "emphasis" to Style.EMPHASIS, "strong" to Style.STRONG, "sup" to Style.SUPERSCRIPT,
            "sub" to Style.SUBSCRIPT, "code" to Style.CODE, "strikethrough" to Style.STRIKE,
        )
    }
}
