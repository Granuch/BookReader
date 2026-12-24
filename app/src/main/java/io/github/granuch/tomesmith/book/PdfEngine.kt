package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension

/**
 * What reads PDF files in this version of Android. Android 15 has learned to tell the words and the links of a page, and
 * to open a file with a password. Android 13 and 14 can do the same after a system update from Google Play, but by
 * another name, and before it they only draw.
 */
internal interface PdfEngine : AutoCloseable {
    val pageCount: Int

    /** Whether [PdfPage.text] and [PdfPage.letters] know anything. */
    val knowsWords: Boolean

    /** Only one page may be open at a time. */
    fun page(index: Int): PdfPage

    companion object {
        /** Whether a file with a password can be opened at all. */
        val takesPasswords get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM || SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13

        /** Throws what the constructors of Android throw: a SecurityException when the file needs another [password]. */
        fun open(file: ParcelFileDescriptor, password: String?): PdfEngine = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> NewPdfEngine(file, password)
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13 -> UpdatedPdfEngine(file, password)
            else -> OldPdfEngine(file)
        }
    }
}

/** An open page. Everything is counted in points, of which 72 are an inch. */
internal interface PdfPage : AutoCloseable {
    val width: Int
    val height: Int

    fun draw(target: Bitmap, place: Matrix)

    /** The words with the breaks of the lines. */
    fun text(): String = ""

    fun letters(): List<PageLetter?> = emptyList()

    fun links(): List<PageLink> = emptyList()
}

private class OldPdfEngine(file: ParcelFileDescriptor) : PdfEngine {
    private val renderer = PdfRenderer(file)
    override val pageCount get() = renderer.pageCount
    override val knowsWords get() = false
    override fun close() = renderer.close()

    override fun page(index: Int) = object : PdfPage {
        private val page = renderer.openPage(index)
        override val width get() = page.width
        override val height get() = page.height
        override fun draw(target: Bitmap, place: Matrix) = page.render(target, null, place, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        override fun close() = page.close()
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private class NewPdfEngine(file: ParcelFileDescriptor, password: String?) : PdfEngine {
    private val renderer = if (password == null) PdfRenderer(file) else PdfRenderer(file, LoadParams.Builder().setPassword(password).build())
    override val pageCount get() = renderer.pageCount
    override val knowsWords get() = true
    override fun close() = renderer.close()

    override fun page(index: Int) = object : PdfPage {
        private val page = renderer.openPage(index)
        override val width get() = page.width
        override val height get() = page.height
        override fun draw(target: Bitmap, place: Matrix) = page.render(target, null, place, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        override fun text() = page.textContents.joinToString("") { it.text }
        override fun letters() = lettersOf(text().length) { i ->
            page.selectContent(SelectionBoundary(i), SelectionBoundary(i + 1))?.selectedTextContents?.firstOrNull()?.let { it.text to it.bounds.firstOrNull() }
        }
        override fun links() = linksFrom(
            { page.gotoLinks.map { linkOf(it.bounds, page = it.destination.pageNumber) } },
            { page.linkContents.map { linkOf(it.bounds, address = webAddress(it.uri.toString())) } },
        )
        override fun close() = page.close()
    }
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private class UpdatedPdfEngine(file: ParcelFileDescriptor, password: String?) : PdfEngine {
    private val renderer = if (password == null) PdfRendererPreV(file) else PdfRendererPreV(file, LoadParams.Builder().setPassword(password).build())
    override val pageCount get() = renderer.pageCount
    override val knowsWords get() = true
    override fun close() = renderer.close()

    override fun page(index: Int) = object : PdfPage {
        private val page = renderer.openPage(index)
        override val width get() = page.width
        override val height get() = page.height
        override fun draw(target: Bitmap, place: Matrix) = page.render(target, null, place, RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY).build())
        override fun text() = page.textContents.joinToString("") { it.text }
        override fun letters() = lettersOf(text().length) { i ->
            page.selectContent(SelectionBoundary(i), SelectionBoundary(i + 1))?.selectedTextContents?.firstOrNull()?.let { it.text to it.bounds.firstOrNull() }
        }
        override fun links() = linksFrom(
            { page.gotoLinks.map { linkOf(it.bounds, page = it.destination.pageNumber) } },
            { page.linkContents.map { linkOf(it.bounds, address = webAddress(it.uri.toString())) } },
        )
        override fun close() = page.close()
    }
}

/**
 * Android gives the text of a page without places, and the place of a piece of it only as a whole. So it is
 * asked for every single letter, which takes less than a tenth of a millisecond for each.
 *
 * [count] is never less than the number of letters: a hyphen at the end of a line is one of them and takes three signs.
 */
private fun lettersOf(count: Int, letter: (Int) -> Pair<String, RectF?>?): List<PageLetter?> = List(count.coerceAtMost(MAX_LETTERS)) { i ->
    val (signs, area) = letter(i) ?: return@List null
    val text = signs.trimEnd('\r', '\n')
    if (area == null || text.isBlank()) null else PageLetter(text, area.left, area.top, area.right, area.bottom, endsLine = text.length < signs.length)
}.dropLastWhile { it == null }

/** One kind of links must not take the other away when Android stumbles over it. */
private fun linksFrom(vararg kinds: () -> List<PageLink>): List<PageLink> = kinds.flatMap { links ->
    try {
        links()
    } catch (e: RuntimeException) {
        Log.w("PdfEngine", "Some links of a page cannot be read", e)
        emptyList()
    }
}

private fun linkOf(bounds: List<RectF>, page: Int? = null, address: String? = null) =
    PageLink(bounds.map { LinkArea(it.left, it.top, it.right, it.bottom) }, page, address)

/** More than the densest page of a newspaper. */
private const val MAX_LETTERS = 40_000
