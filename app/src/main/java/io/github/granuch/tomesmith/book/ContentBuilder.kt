package io.github.granuch.tomesmith.book

/**
 * Collects the text of a book as clean HTML. It is the only place that produces HTML, and it
 * escapes everything it is given, so scripts and styles from a book can never get through.
 *
 * Every text block carries `data-o`, the offset of its first character. White space is collapsed
 * here in the same way a browser does it, so the offsets match what the page contains.
 *
 * A picture between two blocks counts as one character. Otherwise a page with nothing but a picture,
 * such as a cover, would have no place of its own in the book.
 *
 * Sections shorter than [mergeBelow] share one part with the next ones, separated by a page break:
 * turning a page inside a part costs nothing, while every part is a separate web page.
 */
class ContentBuilder(private val partLimit: Int = 40_000, private val mergeBelow: Int = 15_000) {
    enum class Block(val open: String, val close: String) {
        PARAGRAPH("p", "p"),
        TITLE("h2", "h2"),
        SUBTITLE("h3", "h3"),
        QUOTE("p class=\"quote\"", "p"),
        VERSE("p class=\"verse\"", "p"),
        SIGNATURE("p class=\"signature\"", "p"),
        LIST_ITEM("p class=\"item\"", "p"),
    }

    enum class Style(val tag: String) { EMPHASIS("em"), STRONG("strong"), SUPERSCRIPT("sup"), SUBSCRIPT("sub"), CODE("code"), STRIKE("s") }

    private val parts = ArrayList<BookPart>()
    private val chapters = ArrayList<Chapter>()
    private val html = StringBuilder()
    private var partStart = 0
    private var offset = 0

    private var block: Block? = null
    private val body = StringBuilder()

    /** The tags that are open inside the block. */
    private val open = ArrayList<String>()
    private var blockLength = 0
    private var pendingSpace = false

    // Written only in front of something that is shown, so that they never make an empty page.
    private var pendingBreak = false
    private var pendingGap = false
    private var hasText = false

    /** Where the text after the last page break begins. */
    private var pageStart = 0

    private val anchors = HashMap<String, Int>()
    private val targets = HashSet<String>()

    /** Offset of the next character that will be added. */
    val position: Int get() = offset + blockLength

    /** Adds an entry to the table of contents, by default at the current place. */
    fun markChapter(title: String, depth: Int, start: Int = position) {
        chapters += Chapter(collapse(title), start, depth)
    }

    /** Remembers the current place, so that links to [name] can lead here. The first one counts. */
    fun anchor(name: String) {
        // The space that is waiting belongs in front of the place.
        anchors.putIfAbsent(name, if (pendingSpace) position + 1 else position)
    }

    /** Starts a new section, which always begins on a new page. */
    fun startSection() {
        endBlock()
        if (offset - partStart >= mergeBelow) endPart() else pendingBreak = offset > partStart
    }

    fun startBlock(kind: Block) {
        endBlock()
        if (offset - partStart >= partLimit) endPart()
        block = kind
    }

    fun endBlock() {
        val kind = block ?: return
        while (open.isNotEmpty()) endStyle()
        if (blockLength > 0) {
            // Many EPUB files hold several chapters. Close to the top of a page, for example under a picture or a
            // line like "Part one", the title stays where it is.
            if (kind == Block.TITLE && offset > partStart && offset - pageStart >= CHAPTER_AFTER) pendingBreak = true
            flushSeparators()
            hasText = true
            html.append('<').append(kind.open).append(" data-o=\"").append(offset).append("\">").append(body).append("</").append(kind.close).append('>')
            offset += blockLength
        }
        body.setLength(0)
        blockLength = 0
        pendingSpace = false
        block = null
    }

    fun startStyle(style: Style) = startTag(style.tag, "")

    /** A link to a footnote or to another place in the book. [raised] makes it small, like a footnote mark. */
    fun startLink(target: String, raised: Boolean) {
        targets += target
        startTag("a", (if (raised) " class=\"note\"" else "") + mark(target))
    }

    /** Ends the last style or link. */
    fun endStyle() {
        val tag = open.removeLastOrNull() ?: return
        body.append("</").append(tag).append('>')
    }

    private fun startTag(tag: String, attributes: String) {
        ensureBlock()
        flushSpace()
        open += tag
        body.append('<').append(tag).append(attributes).append('>')
    }

    private fun mark(target: String) = " data-t=\"${attribute(target)}\""

    fun text(raw: String) {
        for (c in raw) {
            if (c == ' ' || c == '\n' || c == '\t' || c == '\r' || c == '\u000C') {
                if (blockLength > 0) pendingSpace = true
                continue
            }
            // Characters that XML and HTML do not allow would shift the offsets.
            if (c < ' ' || c == '\uFFFE' || c == '\uFFFF') continue
            ensureBlock()
            flushSpace()
            when (c) {
                '&' -> body.append("&amp;")
                '<' -> body.append("&lt;")
                '>' -> body.append("&gt;")
                else -> body.append(c)
            }
            blockLength++
        }
    }

    fun lineBreak() {
        if (blockLength == 0) return
        pendingSpace = false
        body.append("<br>")
    }

    fun gap() {
        endBlock()
        pendingGap = true
    }

    fun image(id: String) {
        val tag = "<img src=\"/image?id=${java.net.URLEncoder.encode(id, "UTF-8")}\" decoding=\"sync\">"
        if (blockLength > 0) {
            flushSpace()
            body.append(tag)
        } else {
            endBlock()
            flushSeparators()
            html.append("<div class=\"image\" data-o=\"").append(offset).append("\">").append(tag).append("</div>")
            offset++
        }
    }

    fun build(notes: Map<String, String>, language: String?): BookContent {
        endPart()
        if (!hasText) throw BookException(BookError.EMPTY, "The book has no text")
        val places = HashMap<String, Int>()
        val lost = ArrayList<String>()
        for (target in targets) {
            // Without the exact place the file it is in has to do.
            val place = anchors[target] ?: anchors[target.substringBefore('#')]
            if (place != null) places[target] = place.coerceAtMost(offset - 1) else if (target !in notes) lost += target
        }
        return BookContent(
            parts = if (lost.isEmpty()) parts else parts.map { BookPart(withoutLinks(it.html, lost), it.start, it.length) },
            chapters = chapters.filter { it.title.isNotEmpty() }.sortedBy { it.start },
            notes = notes.filterKeys { it in targets },
            places = places,
            language = language,
        )
    }

    /** What leads nowhere must not look like a link. */
    private fun withoutLinks(html: String, targets: List<String>): String {
        val marks = targets.mapTo(HashSet(), ::mark)
        return MARK.replace(html) { if (it.value in marks) "" else it.value }
    }

    private fun endPart() {
        endBlock()
        pendingBreak = false
        pendingGap = false
        if (offset == partStart) return
        parts += BookPart(html.toString(), partStart, offset - partStart)
        html.setLength(0)
        partStart = offset
        pageStart = offset
    }

    private fun flushSeparators() {
        if (pendingBreak) {
            html.append("<div class=\"break\"></div>")
            pageStart = offset
        } else if (pendingGap) html.append("<div class=\"gap\"></div>")
        pendingBreak = false
        pendingGap = false
    }

    private fun ensureBlock() {
        if (block == null) startBlock(Block.PARAGRAPH)
    }

    private fun flushSpace() {
        if (!pendingSpace) return
        pendingSpace = false
        body.append(' ')
        blockLength++
    }

    private fun attribute(value: String) = value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")

    private companion object {
        /** A title after at least so many characters begins a new page. */
        const val CHAPTER_AFTER = 200
    }
}

/** What a reference to a footnote looks like: `1`, `*`, `[12]`, `(a)`. */
internal fun isNoteLabel(text: String): Boolean = NOTE_LABEL.matches(collapse(text))

private val NOTE_LABEL = Regex("\\d{1,4}|[*\u2020\u2021\u00A7]{1,4}|[\\[({][^\\])}]{1,6}[\\])}]")
private val MARK = Regex(" data-t=\"[^\"]*\"")

internal fun collapse(text: String): String = text.trim().replace(WHITE_SPACE, " ")

private val WHITE_SPACE = Regex("[ \\n\\t\\r\\u000C]+")
