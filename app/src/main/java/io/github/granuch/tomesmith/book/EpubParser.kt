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
            Author(name, fileAs?.let(::collapse)?.takeIf { it.isNotEmpty() } ?: sortNameOf(name))
        }
        val cover = cover()
        return BookMetadata(
            title = first("title"),
            authors = authors,
            series = series(refinements),
            genres = opf.all("subject").map { collapse(it.text()) }.filter { it.isNotEmpty() },
            language = first("language"),
            annotation = first("description")?.let { Jsoup.parse(it).text() }?.ifEmpty { null },
            cover = cover ?: firstPicture(),
            identifier = identifierOf(identifier()),
            coverGuessed = cover == null,
        )
    }

    /** A book may have several, and says itself which one is meant. */
    private fun identifier(): String? {
        val all = opf.all("identifier")
        val main = opf.all("package").firstOrNull()?.attr("unique-identifier")
        return (all.firstOrNull { !main.isNullOrEmpty() && it.attr("id") == main } ?: all.firstOrNull())?.text()
    }

    fun content(): BookContent {
        val out = ContentBuilder()
        val notes = EpubNotes()
        val toc = toc()
        val spine = opf.all("itemref").mapNotNull { manifest[it.attr("idref")] }.filter { "html" in it.type || it.path.endsWith("html", true) }
        for (item in spine) {
            val body = body(item.path) ?: continue
            out.startSection()
            out.anchor(item.path)
            val entries = toc.filter { it.path == item.path }
            if (toc.isEmpty()) {
                body.select("h1, h2, h3").firstOrNull()?.let { out.markChapter(it.text(), 0) }
            }
            entries.filter { it.fragment == null }.forEach { out.markChapter(it.title, it.depth) }
            val start = out.position
            val walker = HtmlWalker(out, item.path, entries.filter { it.fragment != null }.groupBy { it.fragment!! }, notes::want)
            walker.walk(body)
            out.endBlock()
            // The mark is missing or sits on something that is not shown: the file is close enough.
            walker.missing().forEach { out.markChapter(it.title, it.depth, start) }
            notes.collect(item.path, body)
        }
        // References from later files, and files that are not a part of the text.
        for (path in notes.waiting()) body(path)?.let { notes.collect(path, it) }
        return out.build(notes.found, first("language"))
    }

    private fun body(path: String): Element? = zip.bytes(path)?.let { Jsoup.parse(it.inputStream(), null, "").body() }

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

    /** Many books have a cover that nobody has marked: the page that the guide calls so, or the first picture before the text. */
    private fun firstPicture(): ByteArray? {
        val guide = opf.all("reference").firstOrNull { "cover" in it.attr("type").lowercase() }?.let { resolve(opfPath, it.attr("href")).first }
        val pages = listOfNotNull(guide) + opf.all("itemref").mapNotNull { manifest[it.attr("idref")]?.path }.take(3)
        for (path in pages.distinct()) {
            if (manifest.values.any { it.path == path && it.type.startsWith("image/") }) return zip.bytes(path)
            val body = body(path) ?: continue
            val picture = body.select("img[src], image").firstOrNull()
            val source = picture?.attributes()?.firstOrNull { it.key.substringAfter(':') in setOf("src", "href") }?.value
            if (!source.isNullOrEmpty()) zip.bytes(resolve(path, source).first)?.let { return it }
            // From here on it is the story, and its pictures belong to it.
            if (body.text().length > 1_500) return null
        }
        return null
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

private val WEB_ADDRESS = Regex("[A-Za-z][A-Za-z0-9+.-]*:.*")

private val Element.local: String get() = tagName().substringAfter(':').lowercase()

private val BLOCKS = setOf(
    "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "ul", "ol", "dl", "dt", "dd", "blockquote", "pre", "table", "tr",
    "section", "article", "figure", "figcaption", "header", "footer", "aside", "main", "center", "hr",
)
private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
private val SKIPPED = setOf("script", "style", "head", "title", "iframe", "object", "audio", "video", "template", "noscript")

/** Whether an EPUB 3 book itself calls the link or the text [kind], for example `noteref`. */
private fun Element.isMarked(kind: String) = kind in attr("epub:type").split(' ') || attr("role") == "doc-$kind"

/** The path and the fragment of a link inside the book, or null for any other one. */
private fun Element.bookLink(base: String): Pair<String, String?>? {
    val href = attr("href").trim()
    return if (href.isEmpty() || WEB_ADDRESS.matches(href)) null else resolve(base, href)
}

/**
 * Collects the texts of footnotes. In an EPUB they are ordinary text somewhere in the book, and a
 * reference is an ordinary link, so what is not clearly a footnote stays a link.
 */
private class EpubNotes {
    private class Wanted(val fragment: String, val certain: Boolean)

    val found = HashMap<String, String>()
    private val wanted = LinkedHashMap<String, ArrayList<Wanted>>()
    private val seen = HashSet<String>()

    /** [certain] when the book itself says that it is a footnote. */
    fun want(path: String, fragment: String, certain: Boolean) {
        if (seen.add("$path#$fragment")) wanted.getOrPut(path) { ArrayList() } += Wanted(fragment, certain)
    }

    fun waiting(): List<String> = wanted.keys.toList()

    fun collect(path: String, body: Element) {
        val notes = wanted.remove(path) ?: return
        val elements = HashMap<String, Element>()
        for (element in body.allElements) {
            for (name in listOf(element.id(), element.attr("name"))) if (name.isNotEmpty()) elements.putIfAbsent(name, element)
        }
        for (note in notes) {
            elements[note.fragment]?.let { text(it, body, note.certain) }?.let { found["$path#${note.fragment}"] = it }
        }
    }

    private fun text(target: Element, body: Element, certain: Boolean): String? {
        val next = target.nextElementSibling()
        val block = when {
            target.local in BLOCKS -> target
            // An empty mark in front of the footnote.
            target.text().isBlank() && next != null && next.local in BLOCKS -> next
            else -> target.parents().firstOrNull { it.local in BLOCKS || it == body }
        }
        if (block == null || block == body) return null
        // A number may as well be a link to a chapter.
        if (!certain && block.allElements.any { it.local in HEADINGS && !isNoteLabel(it.text()) }) return null
        val lines = lines(block).ifEmpty {
            // The number stands alone, and the text follows it.
            generateSequence(block.nextElementSibling()) { it.nextElementSibling() }
                .takeWhile { it.local !in HEADINGS && it.allElements.none { inner -> inner.id().isNotEmpty() } && !isNoteLabel(it.text()) }
                .take(5).flatMap(::lines).toList()
        }
        return lines.joinToString("\n").takeIf { it.isNotEmpty() && (certain || it.length <= LONGEST) }
    }

    /** The paragraphs of a footnote without its number and without the links back to the text. */
    private fun lines(block: Element): List<String> {
        val text = StringBuilder()
        fun visit(node: Node) {
            if (node is TextNode) text.append(node.wholeText.replace('\n', ' '))
            if (node !is Element || node.local in SKIPPED || isWayBack(node)) return
            val breaks = node.local in BLOCKS || node.local == "br"
            if (breaks) text.append('\n')
            node.childNodes().forEach(::visit)
            if (breaks) text.append('\n')
        }
        visit(block)
        val lines = text.split('\n').map(::collapse).filter { it.isNotEmpty() }
        val first = lines.firstOrNull()?.trimStart('.', ')', ']', ':', ' ') ?: return emptyList()
        return (listOf(first) + lines.drop(1)).filter { it.isNotEmpty() && !isNoteLabel(it) }
    }

    private fun isWayBack(link: Element): Boolean {
        if (link.local != "a" || link.bookLink("") == null) return false
        val label = link.text()
        return link.isMarked("backlink") || isNoteLabel(label) || label.none { it.isLetter() }
    }

    private companion object {
        /** Whatever is longer is a chapter and not a footnote. */
        const val LONGEST = 4_000
    }
}

private class HtmlWalker(
    private val out: ContentBuilder,
    private val path: String,
    private val anchors: Map<String, List<TocEntry>>,
    private val onNote: (path: String, fragment: String, certain: Boolean) -> Unit,
) {
    private val found = HashSet<String>()

    fun missing(): List<TocEntry> = anchors.filterKeys { it !in found }.values.flatten()

    fun walk(element: Element, kind: Block = Block.PARAGRAPH) {
        for (node in element.childNodes()) visit(node, kind)
    }

    private fun visit(node: Node, kind: Block) {
        if (node is TextNode) return out.text(node.wholeText)
        if (node !is Element) return
        val tag = node.local
        if (tag in SKIPPED) return
        if (tag in BLOCKS) out.endBlock()
        for (mark in setOf(node.id(), node.attr("name"))) {
            if (mark.isNotEmpty()) out.anchor("$path#$mark")
            if (mark in anchors && found.add(mark)) anchors.getValue(mark).forEach { out.markChapter(it.title, it.depth) }
        }
        when (tag) {
            "br" -> out.lineBreak()
            "hr" -> out.gap()
            "img", "image" -> picture(node)
            "a" -> link(node, kind)
            in STYLES -> {
                out.startStyle(STYLES.getValue(tag))
                walk(node, kind)
                out.endStyle()
            }
            in BLOCKS -> {
                val inner = KINDS[tag] ?: kind
                if (node.childNodes().any { it is TextNode && !it.isBlank || it is Element && it.local !in BLOCKS }) out.startBlock(inner)
                walk(node, inner)
                out.endBlock()
            }
            else -> walk(node, kind)
        }
    }

    private fun link(node: Element, kind: Block) {
        val target = node.bookLink(path)
        val label = node.text()
        // A link around whole paragraphs or around a picture stays plain text.
        if (target == null || label.isBlank() || node.allElements.any { it.local in BLOCKS }) return walk(node, kind)
        val (file, fragment) = target
        val certain = node.isMarked("noteref")
        // The same number in front of the footnote leads back to the text.
        val note = fragment != null && !node.isMarked("backlink") && (certain || isNoteLabel(label) && !beginsLine(node))
        if (note) onNote(file, fragment, certain)
        val raised = note && node.select("sup").isEmpty() && node.parents().none { it.local == "sup" }
        out.startLink(if (fragment == null) file else "$file#$fragment", raised)
        walk(node, kind)
        out.endStyle()
    }

    /** Whether there are no words in front of [link] on its line. */
    private fun beginsLine(link: Element): Boolean {
        var node: Node = link
        while (true) {
            for (before in generateSequence(node.previousSibling()) { it.previousSibling() }) {
                if (before is Element && (before.local in BLOCKS || before.local == "br")) return true
                val text = if (before is TextNode) before.wholeText else (before as? Element)?.text().orEmpty()
                if (text.any { it.isLetterOrDigit() }) return false
            }
            node = (node.parent() as? Element)?.takeIf { it.local !in BLOCKS && it.local != "body" } ?: return true
        }
    }

    private fun picture(node: Element) {
        val href = node.attributes().firstOrNull { it.key == "src" || it.key.substringAfter(':') == "href" }?.value ?: return
        if (href.startsWith("data:") || "://" in href) return
        out.image(resolve(path, href).first)
    }

    private companion object {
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
