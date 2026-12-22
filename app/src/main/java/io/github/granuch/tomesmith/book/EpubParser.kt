package io.github.granuch.tomesmith.book

import io.github.granuch.tomesmith.book.ContentBuilder.Block
import io.github.granuch.tomesmith.book.ContentBuilder.Style
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

/** Reads EPUB 2 and EPUB 3 files. */
class EpubParser {
    fun metadata(file: File): BookMetadata = open(file) { it.metadata() }

    /** Picture ids in the result are paths inside the archive; see [EpubImages]. */
    fun content(file: File): BookContent = open(file) { it.content() }

    private fun <T> open(file: File, block: (EpubPackage) -> T): T = try {
        ZipFile(file).use { block(EpubPackage(it)) }
    } catch (e: IOException) {
        throw BookException(BookError.DAMAGED, "Not a readable EPUB file", e)
    }
}

/** Gives access to the pictures of an open book. */
class EpubImages(file: File) : Closeable {
    private val zip = ZipFile(file)

    fun read(path: String): ByteArray? = zip.bytes(path)

    override fun close() = zip.close()
}

private fun ZipFile.bytes(path: String): ByteArray? {
    val entry = getEntry(path) ?: entries().asSequence().firstOrNull { it.name.equals(path, ignoreCase = true) } ?: return null
    return LimitedInputStream(getInputStream(entry), MAX_BOOK_BYTES).use { it.readBytes() }
}

private class ManifestItem(val path: String, val type: String, val properties: String)

private class TocEntry(val path: String, val fragment: String?, val title: String, val depth: Int)

private class EpubPackage(private val zip: ZipFile) {
    private val opfPath: String
    private val opf: Document
    private val manifest: Map<String, ManifestItem>

    init {
        rejectProtected()
        val container = xml("META-INF/container.xml")
        opfPath = container?.all("rootfile")?.firstOrNull()?.attr("full-path")?.takeIf { it.isNotEmpty() }
            ?: zip.entries().asSequence().map { it.name }.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
            ?: throw BookException(BookError.DAMAGED, "The archive is not an EPUB")
        opf = xml(opfPath) ?: throw BookException(BookError.DAMAGED, "The EPUB description is missing")
        manifest = opf.all("item").associate {
            it.attr("id") to ManifestItem(resolve(opfPath, it.attr("href")).first, it.attr("media-type"), it.attr("properties"))
        }
    }

    fun metadata(): BookMetadata {
        val refinements = opf.all("meta").filter { it.hasAttr("refines") }
        val authors = opf.all("creator").mapNotNull { creator ->
            val name = collapse(creator.text())
            if (name.isEmpty()) return@mapNotNull null
            val id = creator.attr("id")
            val fileAs = refinements.firstOrNull { id.isNotEmpty() && it.attr("refines") == "#$id" && it.attr("property") == "file-as" }?.text()
                ?: creator.attributes().firstOrNull { it.key.substringAfter(':') == "file-as" }?.value
            Author(name, fileAs?.let(::collapse)?.takeIf { it.isNotEmpty() } ?: sortName(name))
        }
        return BookMetadata(
            title = first("title"),
            authors = authors,
            series = series(refinements),
            genres = opf.all("subject").map { collapse(it.text()) }.filter { it.isNotEmpty() },
            language = first("language"),
            annotation = first("description")?.let { Jsoup.parse(it).text() }?.ifEmpty { null },
            cover = cover(),
        )
    }

    fun content(): BookContent {
        val out = ContentBuilder()
        val toc = toc()
        val spine = opf.all("itemref").mapNotNull { manifest[it.attr("idref")] }.filter { "html" in it.type || it.path.endsWith("html", true) }
        for (item in spine) {
            val body = zip.bytes(item.path)?.let { Jsoup.parse(it.inputStream(), null, "").body() } ?: continue
            out.startSection()
            val entries = toc.filter { it.path == item.path }
            if (toc.isEmpty()) {
                body.select("h1, h2, h3").firstOrNull()?.let { out.markChapter(it.text(), 0) }
            }
            entries.filter { it.fragment == null }.forEach { out.markChapter(it.title, it.depth) }
            val start = out.position
            val walker = HtmlWalker(out, item.path, entries.filter { it.fragment != null }.groupBy { it.fragment!! })
            walker.walk(body)
            out.endBlock()
            // The mark is missing or sits on something that is not shown: the file is close enough.
            walker.missing().forEach { out.markChapter(it.title, it.depth, start) }
        }
        return out.build(emptyMap(), first("language"))
    }

    private fun first(tag: String) = opf.all(tag).map { collapse(it.text()) }.firstOrNull { it.isNotEmpty() }

    private fun series(refinements: List<Element>): SeriesRef? {
        val calibre = opf.all("meta").firstOrNull { it.attr("name") == "calibre:series" }?.attr("content")?.let(::collapse)
        if (!calibre.isNullOrEmpty()) {
            return SeriesRef(calibre, opf.all("meta").firstOrNull { it.attr("name") == "calibre:series_index" }?.attr("content")?.toDoubleOrNull())
        }
        val collection = opf.all("meta").firstOrNull { it.attr("property") == "belongs-to-collection" } ?: return null
        val name = collapse(collection.text()).ifEmpty { return null }
        val number = refinements.firstOrNull { it.attr("refines") == "#" + collection.attr("id") && it.attr("property") == "group-position" }
        return SeriesRef(name, number?.text()?.trim()?.toDoubleOrNull())
    }

    private fun cover(): ByteArray? {
        val id = opf.all("meta").firstOrNull { it.attr("name") == "cover" }?.attr("content")
        val item = manifest.values.firstOrNull { "cover-image" in it.properties }
            ?: id?.let { manifest[it] }?.takeIf { it.type.startsWith("image/") }
            ?: manifest.entries.firstOrNull { it.value.type.startsWith("image/") && "cover" in (it.key + it.value.path).lowercase() }?.value
        return item?.let { zip.bytes(it.path) }
    }

    private fun toc(): List<TocEntry> {
        val nav = manifest.values.firstOrNull { "nav" in it.properties.split(' ') }
        if (nav != null) {
            val document = xml(nav.path)
            val list = document?.all("nav")?.let { navs -> navs.firstOrNull { "toc" in it.attr("epub:type") } ?: navs.firstOrNull() }
            val entries = ArrayList<TocEntry>()
            list?.children()?.firstOrNull { it.tagName() == "ol" }?.let { navList(it, nav.path, 0, entries) }
            if (entries.isNotEmpty()) return entries
        }
        val ncxId = opf.all("spine").firstOrNull()?.attr("toc").orEmpty()
        val ncx = manifest[ncxId] ?: manifest.values.firstOrNull { it.type == "application/x-dtbncx+xml" } ?: return emptyList()
        val entries = ArrayList<TocEntry>()
        xml(ncx.path)?.all("navMap")?.firstOrNull()?.let { navPoints(it, ncx.path, 0, entries) }
        return entries
    }

    private fun navList(list: Element, base: String, depth: Int, out: MutableList<TocEntry>) {
        for (item in list.children().filter { it.tagName() == "li" }) {
            item.children().firstOrNull { it.tagName() == "a" }?.let { out.addEntry(base, it.attr("href"), it.text(), depth) }
            item.children().filter { it.tagName() == "ol" }.forEach { navList(it, base, depth + 1, out) }
        }
    }

    private fun navPoints(parent: Element, base: String, depth: Int, out: MutableList<TocEntry>) {
        for (point in parent.children().filter { it.tagName().substringAfter(':') == "navPoint" }) {
            val children = point.children().associateBy { it.tagName().substringAfter(':') }
            out.addEntry(base, children["content"]?.attr("src").orEmpty(), children["navLabel"]?.text().orEmpty(), depth)
            navPoints(point, base, depth + 1, out)
        }
    }

    private fun MutableList<TocEntry>.addEntry(base: String, href: String, title: String, depth: Int) {
        if (href.isEmpty() || title.isBlank()) return
        val (path, fragment) = resolve(base, href)
        add(TocEntry(path, fragment, title, depth))
    }

    private fun xml(path: String): Document? = zip.bytes(path)?.let { Jsoup.parse(it.inputStream(), null, "", Parser.xmlParser()) }

    /** Fonts may be scrambled in ordinary books; anything else encrypted means copy protection. */
    private fun rejectProtected() {
        val encryption = xml("META-INF/encryption.xml") ?: return
        val locked = encryption.all("EncryptedData").any { data ->
            data.all("EncryptionMethod").firstOrNull()?.attr("Algorithm") !in FONT_SCRAMBLING
        }
        if (locked) throw BookException(BookError.PROTECTED, "The book is copy-protected")
    }

    private companion object {
        val FONT_SCRAMBLING = setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")

        fun sortName(name: String): String {
            if (',' in name) return name
            val words = name.split(' ')
            return if (words.size < 2) name else words.last() + ", " + words.dropLast(1).joinToString(" ")
        }
    }
}

private fun Element.all(name: String): List<Element> = allElements.filter { it.tagName().substringAfter(':').equals(name, ignoreCase = true) }

/** Resolves a link inside the archive and returns the path and the fragment. */
private fun resolve(base: String, href: String): Pair<String, String?> {
    val decoded = { s: String -> runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s) }
    val target = decoded(href.substringBefore('#'))
    val fragment = href.substringAfter('#', "").let(decoded).ifEmpty { null }
    if (target.isEmpty()) return base to fragment
    val path = ArrayList<String>()
    val from = if (target.startsWith('/')) emptyList() else base.split('/').dropLast(1)
    for (segment in from + target.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> path.removeLastOrNull()
            else -> path += segment
        }
    }
    return path.joinToString("/") to fragment
}

private class HtmlWalker(private val out: ContentBuilder, private val path: String, private val anchors: Map<String, List<TocEntry>>) {
    private val found = HashSet<String>()

    fun missing(): List<TocEntry> = anchors.filterKeys { it !in found }.values.flatten()

    fun walk(element: Element, kind: Block = Block.PARAGRAPH) {
        for (node in element.childNodes()) visit(node, kind)
    }

    private fun visit(node: Node, kind: Block) {
        if (node is TextNode) return out.text(node.wholeText)
        if (node !is Element) return
        val tag = node.tagName().substringAfter(':').lowercase()
        if (tag in SKIPPED) return
        if (tag in BLOCKS) out.endBlock()
        for (mark in setOf(node.id(), node.attr("name"))) {
            if (mark in anchors && found.add(mark)) anchors.getValue(mark).forEach { out.markChapter(it.title, it.depth) }
        }
        when (tag) {
            "br" -> out.lineBreak()
            "hr" -> out.gap()
            "img", "image" -> picture(node)
            in STYLES -> {
                out.startStyle(STYLES.getValue(tag))
                walk(node, kind)
                out.endStyle()
            }
            in BLOCKS -> {
                val inner = KINDS[tag] ?: kind
                if (node.childNodes().any { it is TextNode && !it.isBlank || it is Element && it.tagName().lowercase() !in BLOCKS }) out.startBlock(inner)
                walk(node, inner)
                out.endBlock()
            }
            else -> walk(node, kind)
        }
    }

    private fun picture(node: Element) {
        val href = node.attributes().firstOrNull { it.key == "src" || it.key.substringAfter(':') == "href" }?.value ?: return
        if (href.startsWith("data:") || "://" in href) return
        out.image(resolve(path, href).first)
    }

    private companion object {
        val SKIPPED = setOf("script", "style", "head", "title", "iframe", "object", "audio", "video", "template", "noscript")
        val BLOCKS = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "ul", "ol", "dl", "dt", "dd", "blockquote", "pre", "table", "tr",
            "section", "article", "figure", "figcaption", "header", "footer", "aside", "main", "center", "hr",
        )
        val KINDS = mapOf(
            "h1" to Block.TITLE, "h2" to Block.TITLE, "h3" to Block.SUBTITLE, "h4" to Block.SUBTITLE, "h5" to Block.SUBTITLE,
            "h6" to Block.SUBTITLE, "blockquote" to Block.QUOTE, "li" to Block.LIST_ITEM,
        )
        val STYLES = mapOf(
            "em" to Style.EMPHASIS, "i" to Style.EMPHASIS, "cite" to Style.EMPHASIS, "strong" to Style.STRONG, "b" to Style.STRONG,
            "sup" to Style.SUPERSCRIPT, "sub" to Style.SUBSCRIPT, "code" to Style.CODE, "tt" to Style.CODE, "s" to Style.STRIKE, "del" to Style.STRIKE,
        )
    }
}
