package io.github.granuch.tomesmith.book

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.zip.DeflaterOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfContentsTest {
    private val file = File.createTempFile("contents", ".pdf")

    @After fun delete() {
        file.delete()
    }

    /** Written like in a file, one character for each byte. */
    private fun bytes(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    /** The objects with their numbers from 1 on. [moved] is how far away from its place the table believes an object to be. */
    private fun pdf(vararg objects: String, trailer: String = "", moved: Int = 0): String {
        val file = StringBuilder("%PDF-1.7\n")
        val places = objects.mapIndexed { i, content -> file.length.also { file.append("${i + 1} 0 obj\n$content\nendobj\n") } }
        val table = file.length
        file.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        places.forEach { file.append("%010d 00000 n \n".format(it + moved)) }
        return file.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R $trailer >>\nstartxref\n$table\n%%EOF\n").toString()
    }

    private val pages = arrayOf("<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R] /Count 3 >>", "<< /Type /Page /Parent 2 0 R >>", "<< /Type /Page /Parent 2 0 R >>", "<< /Type /Page /Parent 2 0 R >>")

    /** Three pages with these entries, the first of which is object 7. */
    private fun outline(vararg entries: String, catalog: String = "", moved: Int = 0) =
        pdf("<< /Type /Catalog /Pages 2 0 R /Outlines 6 0 R $catalog >>", *pages, "<< /First 7 0 R >>", *entries, moved = moved)

    private fun chapters(content: ByteArray, password: String? = null, pageCount: Int = 3): List<Chapter> {
        file.writeBytes(content)
        return PdfFile(file, password).use { it.chapters(pageCount) }
    }

    private fun chapters(content: String) = chapters(bytes(content))

    private val simple = outline("<< /Title (One) /Dest [3 0 R /Fit] /Next 8 0 R /First 9 0 R >>", "<< /Title (Two) /A << /S /GoTo /D [5 0 R /XYZ 0 0 0] >> >>", "<< /Title (Inside of one) /Dest [4 0 R /Fit] >>")
    private val simpleChapters = listOf(Chapter("One", 0, 0), Chapter("Inside of one", 1, 1), Chapter("Two", 2, 0))

    @Test fun entriesLeadToTheirPages() {
        assertEquals(simpleChapters, chapters(simple))
        assertEquals("Pages that Android does not see are left out", listOf(Chapter("One", 0, 0)), chapters(bytes(simple), pageCount = 1))
        assertEquals(emptyList<Chapter>(), chapters(pdf("<< /Type /Catalog /Pages 2 0 R >>", *pages)))
    }

    @Test fun aPlaceMayHaveAName() {
        val entries = arrayOf(
            "<< /Title (Tree) /Dest (b) /Next 8 0 R >>", "<< /Title (Old) /A << /S /GoTo /D /last >> /Next 9 0 R >>",
            "<< /Title (Nowhere) /Dest (x) /Next 10 0 R >>", "<< /Title (Number) /Dest [1 /Fit] /Next 11 0 R >>", "<< /Title (Another file) /A << /S /GoToR /D [0 /Fit] /F (other.pdf) >> >>",
        )
        val catalog = "/Dests << /last << /D [5 0 R /Fit] >> >> /Names << /Dests << /Kids [<< /Limits [(a) (b)] /Names [(a) [3 0 R /Fit] (b) << /D [4 0 R /Fit] >>] >> << /Limits [(c) (d)] /Names [(b) [5 0 R] (d) [5 0 R]] >>] >> >>"
        assertEquals(listOf(Chapter("Tree", 1, 0), Chapter("Old", 2, 0), Chapter("Number", 1, 0)), chapters(outline(*entries, catalog = catalog)))
    }

    /** The links of the first page of 300 x 400 as page and left, top, right, bottom. */
    private fun links(page: String, vararg links: String, catalog: String = "", width: Float = 300f, height: Float = 400f): List<Pair<Int?, List<Int>>>? {
        val numbers = links.indices.joinToString(" ") { "${it + 6} 0 R" }
        file.writeBytes(bytes(pdf(
            "<< /Type /Catalog /Pages 2 0 R $catalog >>", "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R] /Count 3 /MediaBox [0 0 300 400] >>",
            "<< /Type /Page /Parent 2 0 R /Annots [$numbers] $page >>", "<< /Type /Page /Parent 2 0 R >>", "<< /Type /Page /Parent 2 0 R >>",
            *links.map { "<< /Type /Annot /Subtype /Link /Rect [30 340 270 360] $it >>" }.toTypedArray(),
        )))
        return pdfStructure(file, 3)!!.use { it.links(0, width, height) }?.map { link -> link.page to link.areas.single().run { listOf(left, top, right, bottom).map(Math::round) } }
    }

    @Test fun everyKindOfLinkLeadsToItsPage() {
        val kinds = listOf("/Fit", "/FitH 300", "/XYZ 0 400 0", "/XYZ null null null").map { "[5 0 R $it]" } + "(name)"
        val found = links("", *kinds.map { "/Dest $it" }.toTypedArray(), *kinds.map { "/A << /S /GoTo /D $it >>" }.toTypedArray(), catalog = "/Names << /Dests << /Names [(name) [5 0 R /Fit]] >> >>")
        assertEquals(List(10) { 2 to listOf(30, 40, 270, 60) }, found)
        assertEquals("The web and other files are no pages", emptyList<Any>(), links("", "/A << /S /URI /URI (https://example.org) >>", "/A << /S /GoToR /D [0 /Fit] /F (a.pdf) >>", "/Dest [9 0 R /Fit]"))
    }

    @Test fun aLinkIsWhereAndroidShowsIt() {
        val to = "/Dest [4 0 R /Fit]"
        assertEquals("Drawn twice as large", listOf(1 to listOf(60, 80, 540, 120)), links("", to, width = 600f, height = 800f))
        assertEquals("Only a part of the sheet is shown", listOf(1 to listOf(10, 10, 250, 30)), links("/CropBox [20 50 900 370]", to, width = 280f, height = 320f))
        assertEquals("Turned to the right", listOf(1 to listOf(340, 30, 360, 270)), links("/Rotate 90", to, width = 400f, height = 300f))
        assertEquals("Upside down", listOf(1 to listOf(30, 340, 270, 360)), links("/Rotate 180", to))
        assertEquals("Turned to the left", listOf(1 to listOf(40, 30, 60, 270)), links("/Rotate -90", to, width = 400f, height = 300f))
    }

    @Test fun aHeadingWithoutAPlaceBeginsWithWhatIsBelowIt() {
        val found = chapters(outline("<< /Title (Part) /First 8 0 R /Next 9 0 R >>", "<< /Title (Chapter) /Dest [4 0 R /Fit] >>", "<< /Title (Empty) >>"))
        assertEquals(listOf(Chapter("Part", 1, 0), Chapter("Chapter", 1, 1)), found)
    }

    @Test fun entriesInACircleEnd() {
        val found = chapters(outline("<< /Title (A) /Dest [3 0 R] /Next 8 0 R /First 7 0 R >>", "<< /Title (B) /Dest [4 0 R] /Next 7 0 R >>"))
        assertEquals(listOf("A", "B"), found.map { it.title })
        val kids = pdf("<< /Type /Catalog /Pages 2 0 R /Outlines 3 0 R >>", "<< /Kids [2 0 R 5 0 R] >>", "<< /First 4 0 R >>", "<< /Title (A) /Dest [5 0 R] >>", "<< /Type /Page >>")
        assertEquals(listOf(Chapter("A", 0, 0)), chapters(kids))
    }

    @Test fun theSamePageMayComeTwice() {
        val content = simple.replace("/Kids [3 0 R 4 0 R 5 0 R]", "/Kids [3 0 R 3 0 R 5 0 R]")
        assertEquals(listOf(Chapter("One", 0, 0), Chapter("Two", 2, 0)), chapters(content))
    }

    @Test fun aWrongTableIsMadeAnew() {
        assertEquals("Every object is somewhere else", simpleChapters, chapters(outline("<< /Title (One) /Dest [3 0 R /Fit] /Next 8 0 R /First 9 0 R >>", "<< /Title (Two) /Dest [5 0 R] >>", "<< /Title (Inside of one) /Dest [4 0 R /Fit] >>", moved = 7)))
        assertEquals("Something in front of the file", simpleChapters, chapters("HTTP/1.1 200 OK\r\n\r\n$simple"))
        assertEquals("The end is missing", simpleChapters, chapters(simple.substringBefore("xref")))
        assertEquals("The table is somewhere else", simpleChapters, chapters(simple.replace(Regex("startxref\n[0-9]+"), "startxref\n12")))
        assertThrows(IOException::class.java) { chapters("%PDF-1.4 and nothing else") }
        assertThrows(IOException::class.java) { chapters("") }
    }

    @Test fun aNewerPartOfTheFileComesFirst() {
        val at = simple.length
        val old = simple.substringAfter("startxref\n").substringBefore("\n")
        val entry = "8 0 obj\n<< /Title (New) /Dest [4 0 R] >>\nendobj\n"
        val changed = simple + "${entry}xref\n8 1\n%010d 00000 n \ntrailer\n<< /Size 10 /Root 1 0 R /Prev $old >>\nstartxref\n${at + entry.length}\n%%%%EOF".format(at)
        val expected = listOf(Chapter("One", 0, 0), Chapter("Inside of one", 1, 1), Chapter("New", 1, 0))
        assertEquals(expected, chapters(changed))
        assertEquals("Also when the table is made anew", expected, chapters(changed.replace("startxref", "")))
    }

    private fun packed(content: ByteArray) = String(ByteArrayOutputStream().also { DeflaterOutputStream(it).use { output -> output.write(content) } }.toByteArray(), Charsets.ISO_8859_1)

    /** As most programs write it today: the objects are packed together, and so is their table, of which every row only says what is different. */
    private fun packedPdf(): String {
        val objects = listOf("<< /Type /Catalog /Pages 2 0 R /Outlines 6 0 R >>", *pages, "<< /First 7 0 R >>", "<< /Title (Packed) /Dest [5 0 R /Fit] >>")
        val starts = objects.runningFold(0) { at, content -> at + content.length + 1 }
        val head = objects.indices.joinToString(" ") { "${it + 1} ${starts[it]}" } + " "
        val stream = packed(bytes(head + objects.joinToString(" ")))
        val file = StringBuilder("%PDF-1.7\n")
        val place = file.length
        file.append("8 0 obj\n<< /Type /ObjStm /N ${objects.size} /First ${head.length} /Filter /FlateDecode /Length ${stream.length} >>\nstream\n$stream\nendstream\nendobj\n")
        val table = file.length
        val rows = listOf(listOf(0, 0, 0, 0)) + objects.indices.map { listOf(2, 0, 8, it) } + listOf(listOf(1, place shr 8, place and 255, 0), listOf(1, table shr 8, table and 255, 0))
        val less = rows.flatMapIndexed { y, row -> listOf(2) + row.mapIndexed { x, value -> value - (if (y > 0) rows[y - 1][x] else 0) } }
        val content = packed(ByteArray(less.size) { less[it].toByte() })
        file.append("9 0 obj\n<< /Type /XRef /Size 10 /Root 1 0 R /W [1 2 1] /Filter /FlateDecode /DecodeParms << /Predictor 12 /Columns 4 >> /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n")
        return file.append("startxref\n$table\n%%EOF\n").toString()
    }

    @Test fun objectsMayBePackedTogether() {
        val expected = listOf(Chapter("Packed", 2, 0))
        assertEquals(expected, chapters(packedPdf()))
        assertEquals("Without the table", expected, chapters(packedPdf().substringBefore("startxref")))
        assertEquals("With a wrong length", expected, chapters(packedPdf().replace(Regex("/Length [0-9]+"), "/Length 3")))
    }

    @Test fun titlesAreWrittenInManyWays() {
        fun title(written: String) = chapters(outline("<< /Title $written /Dest [3 0 R] >>")).single().title
        assertEquals("A (b) c", title("(A \\(b\\) \\\n\\143)"))
        assertEquals("Two (2) lines", title("(Two (2)\r\nlines)"))
        assertEquals("Глава 1", title("<FEFF 0413 043B 0430 0432 0430 0020 0031>"))
        assertEquals("Глава", title("<FFFE13043B0430043204 3004>"))
        assertEquals("Глава", title("<EFBBBFD093D0BBD0B0D0B2D0B0>"))
        assertEquals("With a language", "Hi", title("<FEFF001B0065006E001B00480069>"))
        assertEquals("\u201CNa\u00EFve\u201D \u2014 \u2026", title("<8D4E61EF76658E208420 83>"))
        assertEquals("a b", title("(  a\\t \\000 b )"))
    }

    @Test fun oldCyrillicTitlesAreRecognized() {
        val titles = listOf("Введение", "Глава первая. Основы", "Chapter 2", "Заключение")
        assertEquals(titles, titles(titles.map { it.toByteArray(charset("windows-1251")) }))
        assertEquals(titles, titles(titles.map { it.toByteArray() }))
        for (old in listOf("IBM866", "KOI8-R")) assertEquals(old, titles, titles(titles.map { it.toByteArray(charset(old)) }))
        val western = listOf("Pr\u00E9face", "Les \u00E9l\u00E8ves", "\u00C9t\u00E9")
        assertEquals(western, titles(western.map(::bytes)))
        val signs = listOf("\u201CA\u201D \u2014 \u2026", "\u2022 B")
        assertEquals("The signs of a PDF lie where DOS has letters", signs, titles(listOf(bytes("\u008DA\u008E \u0084 \u0083"), bytes("\u0080 B"))))
        assertEquals(emptyList<String>(), titles(emptyList()))
    }

    @Test fun encryptedFilesAreRead() {
        val expected = listOf(Chapter("Hidden words", 1, 0))
        assertEquals("Only printing is forbidden", expected, chapters(Base64.getDecoder().decode(RC4), pageCount = 2))
        for (locked in listOf(AES, AES_256).map { Base64.getDecoder().decode(it) }) {
            assertEquals(expected, chapters(locked, "geheim", 2))
            assertEquals("The one of the owner", expected, chapters(locked, "own", 2))
            for (wrong in listOf(null, "Geheim")) assertThrows(RuntimeException::class.java) { chapters(locked, wrong, 2) }
        }
    }

    @Test fun aFileThatTakesTooLongIsGivenUp() {
        file.writeBytes(bytes(simple.substringBefore("xref")))
        assertThrows(RuntimeException::class.java) { PdfFile(file, timeout = -1) }
        val deep = "[".repeat(10_000)
        assertTrue(chapters(outline("<< /Title (A) /Dest $deep >>")).isEmpty())
    }

    private companion object {
        /** Two pages and one entry. This file has an empty password, the others have "geheim" and "own" for the owner. */
        const val RC4 = "JVBERi0xLjQKJb/3ov4KMSAwIG9iago8PCAvT3V0bGluZXMgMiAwIFIgL1BhZ2VzIDMgMCBSIC9UeXBlIC9DYXRhbG9nID4+CmVuZG9iagoyIDAgb2JqCjw8IC9Db3VudCAxIC9GaXJzdCA0IDAgUiAvTGFzdCA0" +
        "IDAgUiAvVHlwZSAvT3V0bGluZXMgPj4KZW5kb2JqCjMgMCBvYmoKPDwgL0NvdW50IDIgL0tpZHMgWyA1IDAgUiA2IDAgUiBdIC9UeXBlIC9QYWdlcyA+PgplbmRvYmoKNCAwIG9iago8PCAvQ291bnQgMCAvRGVz" +
        "dCBbIDYgMCBSIC9GaXQgXSAvUGFyZW50IDIgMCBSIC9UaXRsZSA8NTczYmMwNmJjMDAwYzA2MGVhOWMwMmY3PiA+PgplbmRvYmoKNSAwIG9iago8PCAvTWVkaWFCb3ggWyAwIDAgOSA5IF0gL1BhcmVudCAzIDAg" +
        "UiAvVHlwZSAvUGFnZSA+PgplbmRvYmoKNiAwIG9iago8PCAvTWVkaWFCb3ggWyAwIDAgOSA5IF0gL1BhcmVudCAzIDAgUiAvVHlwZSAvUGFnZSA+PgplbmRvYmoKNyAwIG9iago8PCAvRmlsdGVyIC9TdGFuZGFy" +
        "ZCAvTGVuZ3RoIDEyOCAvTyA8NjVmYmVlYjc2ZTQ2OTFiN2RjNGJhYmU1YjkxMWNlODcxOTZmMzlkMGNmZGEwZjAwOTIwODM4MzI3NDEzYTcxND4gL1AgLTEwMjggL1IgMyAvVSA8NzY0NjY4ODMyNzNlZTk0NDY0" +
        "OWZmOTI0ZjhiZjgxZTIwMDIxNDQ2OTkwYjllNDExNDA3MWE0ZDkxMDQ5ODRjMT4gL1YgMiA+PgplbmRvYmoKeHJlZgowIDgKMDAwMDAwMDAwMCA2NTUzNSBmIAowMDAwMDAwMDE1IDAwMDAwIG4gCjAwMDAwMDAw" +
        "ODAgMDAwMDAgbiAKMDAwMDAwMDE1MSAwMDAwMCBuIAowMDAwMDAwMjE2IDAwMDAwIG4gCjAwMDAwMDAzMTUgMDAwMDAgbiAKMDAwMDAwMDM4NCAwMDAwMCBuIAowMDAwMDAwNDUzIDAwMDAwIG4gCnRyYWlsZXIg" +
        "PDwgL1Jvb3QgMSAwIFIgL1NpemUgOCAvSUQgWzw1M2EzMDEyZWFiNzc0YzY3YzA5NTViMzYzY2VmZWZjOT48NTNhMzAxMmVhYjc3NGM2N2MwOTU1YjM2M2NlZmVmYzk+XSAvRW5jcnlwdCA3IDAgUiA+PgpzdGFy" +
        "dHhyZWYKNjYzCiUlRU9GCg=="

        const val AES = "JVBERi0xLjYKJb/3ov4KMSAwIG9iago8PCAvT3V0bGluZXMgNiAwIFIgL1BhZ2VzIDMgMCBSIC9UeXBlIC9DYXRhbG9nID4+CmVuZG9iagoyIDAgb2JqCjw8IC9UeXBlIC9PYmpTdG0gL0xlbmd0aCAxOTIgL0Zp" +
        "bHRlciAvRmxhdGVEZWNvZGUgL04gNSAvRmlyc3QgMjcgPj4Kc3RyZWFtCtfT/3wjrXsAjcrbDNtumvV2HevgDjhJkS6EozviJi9QlRyviTHJcTWlfynFut7t3aHEWr9TTWgIRFokLsVvccaF2/E0gGAiLxpeNO0f" +
        "hmLnqinVfzTIz3DLLY/egVeEQ2IN7DshBzy9/QcQrddSXBUb/Hx7K9dOQYryNsj5leQAQmd/hp5UWv/EIzy23RxQPeOk3w6EPNoXIAeZSToCi+XPHEEHRLRMlZYxBZvmJi15opfNYD32H5Q7xHZcPzW/eAplbmRz" +
        "dHJlYW0KZW5kb2JqCjggMCBvYmoKPDwgL0NGIDw8IC9TdGRDRiA8PCAvQXV0aEV2ZW50IC9Eb2NPcGVuIC9DRk0gL0FFU1YyIC9MZW5ndGggMTYgPj4gPj4gL0ZpbHRlciAvU3RhbmRhcmQgL0xlbmd0aCAxMjgg" +
        "L08gPDJhMjFjODhjNDk1ZTMzNDlmNjE1YWJjNmNjYWFhYjhmNzkxN2M2OWMxZWJhMWZhZWJkYjI0MWE0MmVjMGUxNjI+IC9PRSA8PiAvUCAtMTAyOCAvUiA0IC9TdG1GIC9TdGRDRiAvU3RyRiAvU3RkQ0YgL1Ug" +
        "PDIxZTE0YzVkYzVlNzM1YzZlMDc4MGM4YTMxZjhhNDliMDAyMTQ0Njk5MGI5ZTQxMTQwNzFhNGQ5MTA0OTg0YzE+IC9VRSA8PiAvViA0ID4+CmVuZG9iago5IDAgb2JqCjw8IC9UeXBlIC9YUmVmIC9MZW5ndGgg" +
        "MzggL0ZpbHRlciAvRmxhdGVEZWNvZGUgL0RlY29kZVBhcm1zIDw8IC9Db2x1bW5zIDQgL1ByZWRpY3RvciAxMiA+PiAvVyBbIDEgMiAxIF0gL1Jvb3QgMSAwIFIgL1NpemUgMTAgL0lEIFs8NTNhMzAxMmVhYjc3" +
        "NGM2N2MwOTU1YjM2M2NlZmVmYzk+PDUzYTMwMTJlYWI3NzRjNjdjMDk1NWIzNjNjZWZlZmM5Pl0gL0VuY3J5cHQgOCAwIFIgPj4Kc3RyZWFtCnicY2IAAiZGBn4GJgYGRxBrE4jFwIhO/Gcs/sPEwGjDAAA3kgPJ" +
        "CmVuZHN0cmVhbQplbmRvYmoKc3RhcnR4cmVmCjY4OQolJUVPRgo="

        const val AES_256 = "JVBERi0xLjcKJb/3ov4KMSAwIG9iago8PCAvRXh0ZW5zaW9ucyA8PCAvQURCRSA8PCAvQmFzZVZlcnNpb24gLzEuNyAvRXh0ZW5zaW9uTGV2ZWwgOCA+PiA+PiAvT3V0bGluZXMgNiAwIFIgL1BhZ2VzIDMgMCBS" +
        "IC9UeXBlIC9DYXRhbG9nID4+CmVuZG9iagoyIDAgb2JqCjw8IC9UeXBlIC9PYmpTdG0gL0xlbmd0aCAxOTIgL0ZpbHRlciAvRmxhdGVEZWNvZGUgL04gNSAvRmlyc3QgMjcgPj4Kc3RyZWFtCuCCTheHJpNI0aFX" +
        "MyOcOUfRWLpHJHH6zejns4PKbpX+zC7l9nA9I8Xk/cRPMU/Mk6r/BZ8d+TGdTi0Q8jAHBbe/86ZmGB5XMbISRE39vc4hQjiBeN4VVJGw/Er0EnnVALr7Xmh1K+p6ZTYETrEc6Acb4w4bIItb+E6fVc8VW3udgYda" +
        "cZJaDEoBS8bqrEySE6Xnw26G6LzAJ1vWQWLG5iKOvvtr8e3bqj64cPxuL0pVGJRsWUnjfmmSsrFGdWp6cQplbmRzdHJlYW0KZW5kb2JqCjggMCBvYmoKPDwgL0NGIDw8IC9TdGRDRiA8PCAvQXV0aEV2ZW50IC9E" +
        "b2NPcGVuIC9DRk0gL0FFU1YzIC9MZW5ndGggMzIgPj4gPj4gL0ZpbHRlciAvU3RhbmRhcmQgL0xlbmd0aCAyNTYgL08gPDY0Yjk3ZGUzZWU5YzViNWZjMWIxOWU0YWEyYTgyN2I0NDZkYTdhNzI0MDI3ZTJiYzMx" +
        "YTU5NGUyMDZkMDc2YWNlNmQyNTYwZDg4MWZhOTVlMDAzZmJhYTJmMzJmM2I5Yz4gL09FIDw2ZjljYTgxNGE0OGYxYzkzNGE4YzgxNmIzZmRkOWM4MmYwMjBmM2YzYzQ1ZDExYzU2YzUwMTQ4MmRlYzM3NjI0PiAv" +
        "UCAtMTAyOCAvUGVybXMgPGYyODUxZjIwNWEwYzJhNTllM2ViN2NmNDY5ODhjNDg5PiAvUiA2IC9TdG1GIC9TdGRDRiAvU3RyRiAvU3RkQ0YgL1UgPGRlMTNiZjgzYTVjNzlkNDBjZTQxYzA4MDI5ZmI2NDQyYTIw" +
        "NGQ4YTBiZGQ5MmI4ZGFmNTg5YTY3NWQyZmE2NjFkOWFkZGFiOTg2NzhhMzcwZDM0ZmU5OTI0NmVjMjAwYT4gL1VFIDxhN2I0YmYwMTM1MTU5NWQyNWY1N2Y0OWY1ZTNhOTA2NmFjM2Q2MjA5OTM3NmI0YTFlMWZh" +
        "MGM5MGU4OGYwNjNiPiAvViA1ID4+CmVuZG9iago5IDAgb2JqCjw8IC9UeXBlIC9YUmVmIC9MZW5ndGggMzggL0ZpbHRlciAvRmxhdGVEZWNvZGUgL0RlY29kZVBhcm1zIDw8IC9Db2x1bW5zIDQgL1ByZWRpY3Rv" +
        "ciAxMiA+PiAvVyBbIDEgMiAxIF0gL1Jvb3QgMSAwIFIgL1NpemUgMTAgL0lEIFs8NTNhMzAxMmVhYjc3NGM2N2MwOTU1YjM2M2NlZmVmYzk+PDUzYTMwMTJlYWI3NzRjNjdjMDk1NWIzNjNjZWZlZmM5Pl0gL0Vu" +
        "Y3J5cHQgOCAwIFIgPj4Kc3RyZWFtCnicY2IAAiZGBn4GJgaGZhCrAMRiYEQn/jNu/cPEwKTGAAA6gQP2CmVuZHN0cmVhbQplbmRvYmoKc3RhcnR4cmVmCjk4OQolJUVPRgo="
    }
}
