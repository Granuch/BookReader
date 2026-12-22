package io.github.granuch.tomesmith.book

import java.io.File

/** Reads plain text. It has no marks at all, so paragraphs and chapters are recognized by their form. */
class TxtParser {
    /** A text says nothing about itself, but one without any words is not a book. */
    fun metadata(file: File): BookMetadata {
        if (read(file, null).isBlank()) throw BookException(BookError.EMPTY, "The file has no text")
        return BookMetadata(null, emptyList(), null, emptyList(), null, null, null)
    }

    /** [encoding] is what the user has chosen, or null to find it out. */
    fun content(file: File, encoding: TextEncoding?): BookContent {
        val out = ContentBuilder()
        for (block in textBlocks(read(file, encoding))) {
            when (block) {
                TextBlock.Gap -> out.gap()
                is TextBlock.Heading -> {
                    out.startSection()
                    out.startBlock(ContentBuilder.Block.TITLE)
                    out.markChapter(block.text, 0)
                    out.text(block.text)
                    out.endBlock()
                }
                is TextBlock.Paragraph -> {
                    out.startBlock(ContentBuilder.Block.PARAGRAPH)
                    out.text(block.text)
                    out.endBlock()
                }
            }
        }
        return out.build(emptyMap(), null)
    }

    private fun read(file: File, encoding: TextEncoding?): String {
        if (file.length() > MAX_TEXT_BYTES) throw BookException(BookError.TOO_LARGE, "The text is too large")
        val data = file.readBytes()
        return decode(data, encoding ?: detectEncoding(data))
    }

    private companion object {
        /** The longest novels have about 10 megabytes. */
        const val MAX_TEXT_BYTES = 50L * 1024 * 1024
    }
}

internal sealed interface TextBlock {
    data class Paragraph(val text: String) : TextBlock

    data class Heading(val text: String) : TextBlock

    /** A visible pause between scenes. */
    data object Gap : TextBlock
}

private const val NUMBER = "\\d{1,3}|[IVXLCМХ]{1,7}|[а-яіїє]*(?:перв|втор|трет|четв[её]рт|пят|шест|седьм|восьм|девят|десят|надцат|двадцат|перш|друг|четверт|п[’']ят|шост|сьом|восьм|дев[’']ят)[а-яіїє]*|" +
    "one|two|three|four|five|six|seven|eight|nine|ten|first|second|third|fourth|fifth"
private val CHAPTER = Regex("(?:глава|часть|книга|том|розділ|частина|chapter|part|book|volume)\\s+(?:$NUMBER)(?:[^\\p{L}\\d].*)?", RegexOption.IGNORE_CASE)
private val NAMED = Regex("(?:пролог|эпилог|епілог|предисловие|послесловие|введение|заключение|передмова|післямова|prologue|epilogue|preface|foreword|introduction|afterword)[.:]?", RegexOption.IGNORE_CASE)
private val ROMAN = Regex("[IVXLC]{1,7}\\.?")

/** Turns lines into paragraphs. Many old files break the lines at a fixed width, and those are joined again. */
internal fun textBlocks(text: String): List<TextBlock> {
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ').split('\n', '\u000C')
    val lengths = lines.map { it.trim().length }.filter { it > 0 }.sorted()
    if (lengths.isEmpty()) return emptyList()
    val width = lengths[(lengths.size - 1) * 9 / 10]
    // In a text without fixed lines a paragraph is one line, so there are always some long ones.
    val wrapped = lengths.last() <= 120 && width >= 45 && lengths.count { it > width * 3 / 4 } > lengths.size / 3
    val blocks = ArrayList<TextBlock>()
    val paragraph = StringBuilder()
    fun flush() {
        if (paragraph.isNotEmpty()) blocks += TextBlock.Paragraph(paragraph.toString())
        paragraph.setLength(0)
    }
    var blank = 0
    var previous = 0
    lines.forEachIndexed { i, line ->
        val words = line.trim()
        if (words.isEmpty()) {
            flush()
            blank++
            return@forEachIndexed
        }
        val alone = (blank > 0 || blocks.isEmpty() && paragraph.isEmpty()) && lines.getOrNull(i + 1).isNullOrBlank()
        if (isHeading(words, alone)) {
            flush()
            blocks += TextBlock.Heading(words)
        } else {
            if (blank > 1 && blocks.lastOrNull() is TextBlock.Paragraph) blocks += TextBlock.Gap
            val begins = !wrapped || line.startsWith("  ") || line.startsWith('\t') || words.first() in "—–" || words.startsWith("- ") || previous < width / 2
            if (begins) flush()
            if (paragraph.isNotEmpty()) paragraph.append(' ')
            paragraph.append(words)
        }
        blank = 0
        previous = words.length
    }
    flush()
    return blocks
}

/** A line in the middle of the text may begin with "Part", so a heading is short and does not end like a sentence. */
private fun isHeading(line: String, alone: Boolean): Boolean =
    line.length <= 80 && (CHAPTER.matches(line) && line.last() !in ",;" || NAMED.matches(line) || alone && ROMAN.matches(line))
