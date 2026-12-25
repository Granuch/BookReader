package io.github.granuch.tomesmith.library

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.reader.percentOf
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val MARKDOWN = "text/markdown"

/** The words of the interface that go into an exported file. [colors] are the names of the colors. */
class ExportWords(val note: String, val colors: Map<QuoteColor, String>, language: String, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val format = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag(language))

    fun date(time: Long): String = format.format(Instant.ofEpochMilli(time).atZone(zone))
}

/** The quotes as Markdown: every book has a heading, and every quote its note, color, place and day. */
fun quotesAsMarkdown(groups: List<BookQuotes>, words: ExportWords): String = groups.joinToString("\n") { group ->
    buildString {
        append("# ").append(plain(group.book.title.replace('\n', ' '))).append('\n')
        group.book.authors?.let { append('\n').append(plain(it)).append('\n') }
        for (quote in group.quotes) {
            // An empty line inside of the quote keeps its paragraphs apart.
            append('\n').append(quote.text.lines().filter { it.isNotBlank() }.joinToString("\n>\n") { "> " + plain(it.trim()) }).append('\n')
            quote.note?.let { note -> append("\n**").append(words.note).append(":** ").append(note.lines().filter { it.isNotBlank() }.joinToString("\n\n") { plain(it.trim()) }).append('\n') }
            val percent = group.book.length?.takeIf { it > 0 }?.let { "${percentOf(quote.startOffset, it)}%" }
            append("\n*").append(listOfNotNull(words.colors[quote.color], percent, words.date(quote.createdAt)).joinToString(", ")).append("*\n")
        }
    }
}

/** Words of a book must stay as they are, also when they look like signs of Markdown. */
private fun plain(line: String): String = line.replace(SIGNS) { "\\" + it.value }.replace(LIST) { it.groupValues[1] + "\\" + it.groupValues[2] }

/** The dollar begins a formula and two equal signs a mark in Obsidian. */
private val SIGNS = Regex("[\\\\`*_\\[\\]<>#$~|]|=(?==)|&(?=#?\\w+;)")

/** What would become a list at the beginning of a line. */
private val LIST = Regex("^(\\d{0,9})([-+.)])(?=\\s|$)")

/** A name for the file that every phone and computer accepts. [title] is null for several books. */
fun exportName(title: String?): String =
    title.orEmpty().replace(FORBIDDEN, " ").replace(Regex("\\s+"), " ").trim(' ', '.').take(80).trim().ifEmpty { "Quotes" } + ".md"

private val FORBIDDEN = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

/** Returns false when the file cannot be written. */
internal suspend fun writeExport(context: Context, target: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
    try {
        val output = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("The folder gives no access")
        output.use { it.write(text.toByteArray()) }
        true
    } catch (e: IOException) {
        Log.w("QuoteExport", "The quotes cannot be saved", e)
        false
    } catch (e: SecurityException) {
        Log.w("QuoteExport", "The quotes may not be saved there", e)
        false
    }
}

internal fun exportFile(folder: File, title: String?, text: String): Pair<File, String> = File(folder, exportName(title)).apply { writeText(text) } to MARKDOWN
