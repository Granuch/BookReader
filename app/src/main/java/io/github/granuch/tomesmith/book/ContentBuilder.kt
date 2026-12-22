package io.github.granuch.tomesmith.book

/**
 * Collects the text of a book as clean HTML. It is the only place that produces HTML, and it
 * escapes everything it is given, so scripts and styles from a book can never get through.
 *
 * Every text block carries `data-o`, the offset of its first character. White space is collapsed
 * here in the same way a browser does it, so the offsets match what the page contains.
 */
class ContentBuilder(private val partLimit: Int = 40_000) {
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
    private val styles = ArrayList<Style>()
    private var blockLength = 0
    private var pendingSpace = false

    /** Offset of the next character that will be added. */
    val position: Int get() = offset + blockLength

    /** Adds an entry to the table of contents at the current place. */
    fun markChapter(title: String, depth: Int) {
        chapters += Chapter(collapse(title), position, depth)
    }

    /** Starts a new part, which always begins on a new page. */
    fun startPart() {
        endBlock()
        if (offset == partStart) return
        parts += BookPart(html.toString(), partStart, offset - partStart)
        html.setLength(0)
        partStart = offset
    }

    fun startBlock(kind: Block) {
        endBlock()
        if (offset - partStart >= partLimit) startPart()
        block = kind
    }

    fun endBlock() {
        val kind = block ?: return
        while (styles.isNotEmpty()) endStyle()
        if (blockLength > 0) {
            html.append('<').append(kind.open).append(" data-o=\"").append(offset).append("\">").append(body).append("</").append(kind.close).append('>')
            offset += blockLength
        }
        body.setLength(0)
        blockLength = 0
        pendingSpace = false
        block = null
    }

    fun startStyle(style: Style) {
        ensureBlock()
        flushSpace()
        styles += style
        body.append('<').append(style.tag).append('>')
    }

    fun endStyle() {
        val style = styles.removeLastOrNull() ?: return
        body.append("</").append(style.tag).append('>')
    }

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
        html.append("<div class=\"gap\"></div>")
    }

    /** Marks [label] as a reference to the note [id]. */
    fun noteReference(id: String, label: String) {
        ensureBlock()
        val text = collapse(label)
        if (text.isEmpty()) return
        flushSpace()
        body.append("<a class=\"note\" data-note=\"").append(attribute(id)).append("\">")
        text(text)
        body.append("</a>")
    }

    fun image(id: String) {
        val tag = "<img src=\"/image?id=${java.net.URLEncoder.encode(id, "UTF-8")}\">"
        if (blockLength > 0) {
            flushSpace()
            body.append(tag)
        } else {
            endBlock()
            html.append("<div class=\"image\">").append(tag).append("</div>")
        }
    }

    fun build(notes: Map<String, String>, language: String?): BookContent {
        startPart()
        if (parts.isEmpty()) throw BookException(BookError.EMPTY, "The book has no text")
        if (html.isNotEmpty()) {
            // Pictures after the last line of text belong to the last part.
            val last = parts.removeAt(parts.lastIndex)
            parts += BookPart(last.html + html, last.start, last.length)
        }
        return BookContent(parts, chapters.filter { it.title.isNotEmpty() }, notes, language)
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
}

internal fun collapse(text: String): String = text.trim().replace(WHITE_SPACE, " ")

private val WHITE_SPACE = Regex("[ \\n\\t\\r\\u000C]+")
