package io.github.granuch.tomesmith.catalog

import android.net.Uri
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** With answers in the form of the real ones, but never over the network. */
@RunWith(AndroidJUnit4::class)
class CatalogTest {
    private val asked = ArrayList<Pair<Uri, Map<String, String>>>()
    private var answer = "{}"
    private val fetch: Fetch = { address, headers, _ -> asked += address.toUri() to headers; answer.toByteArray() }
    private val open = OpenLibrary(fetch)
    private val google = GoogleBooks("SECRET", fetch)

    @Test fun openLibraryPrefersTheEditionInTheSameLanguage() {
        answer = """{"docs":[
            {"title":"The Steppe","author_name":["Антон Чехов"," "],"first_publish_year":1888,"cover_i":1,"editions":{"docs":[{"title":"Степь","cover_i":2}]}},
            {"title":"Alone","first_publish_year":0,"cover_i":-1,"editions":{"docs":[]}},
            {"title":null,"author_name":["Nobody"]},
            {"title":"Alone","first_publish_year":0}]}"""
        fun cover(size: String) = "https://covers.openlibrary.org/b/id/2-$size.jpg?default=false"
        assertEquals(
            listOf(CatalogBook("Степь", listOf("Антон Чехов"), 1888, cover("M"), cover("L"), "Open Library"), CatalogBook("Alone", emptyList(), null, null, null, "Open Library")),
            open.search("Степь", "Чехов"),
        )
    }

    @Test fun googleBooksHasTitlesInTwoPartsAndCoversWithACurl() {
        val cover = "http://books.google.com/books/content?id=a&printsec=frontcover&img=1&zoom=1&edge=curl&source=gbs_api"
        answer = """{"items":[
            {"volumeInfo":{"title":"Mistborn","subtitle":"The Final Empire","authors":["Brandon Sanderson"],"publishedDate":"2006-07-17","description":"<p>Ash falls.</p><b>A thief</b> &amp; a plan<br/>Why?","imageLinks":{"thumbnail":"$cover"}}},
            {"volumeInfo":{"title":"Кобзар","publishedDate":"?","imageLinks":{"thumbnail":"https://example.com/spy.png"}}}]}"""
        val plain = "https://books.google.com/books/content?id=a&printsec=frontcover&img=1&zoom=1&source=gbs_api"
        assertEquals(
            listOf(
                CatalogBook("Mistborn. The Final Empire", listOf("Brandon Sanderson"), 2006, plain, "$plain&fife=w600-h900", "Google Books", "Ash falls.\nA thief & a plan\nWhy?"),
                CatalogBook("Кобзар", emptyList(), null, null, null, "Google Books"),
            ),
            google.search("Mistborn", ""),
        )
        answer = """{}"""
        assertEquals("Nothing found", emptyList<CatalogBook>(), google.search("zxqv", ""))
    }

    @Test fun onlyTheWordsOnTheScreenAreSent() {
        answer = """{"docs":[]}"""
        open.search(" Степь & Co ", "")
        val first = asked.single().first
        assertEquals("openlibrary.org" to "Степь & Co", first.host to first.getQueryParameter("title"))
        assertEquals(setOf("title", "fields", "limit"), first.queryParameterNames)
        google.search("The \"Steppe\"", "Chekhov")
        val (second, headers) = asked.last()
        assertEquals("intitle:\"The  Steppe\" inauthor:\"Chekhov\"", second.getQueryParameter("q"))
        assertEquals(mapOf("X-goog-api-key" to "SECRET"), headers)
        assertFalse("The key does not belong into an address", "SECRET" in second.toString())
        for (catalog in listOf(open, google)) assertEquals(emptyList<CatalogBook>(), catalog.search(" ", ""))
        assertEquals("Without words nobody is asked", 2, asked.size)
    }

    @Test fun openLibraryIsAskedWithFewerWordsWhenItFindsNothing() {
        fun words() = asked.map { (address, _) -> address.getQueryParameter("title") to address.getQueryParameter("author") }.also { asked.clear() }
        answer = """{"docs":[]}"""
        open.search("Обломов. Роман", "Иван Александрович Гончаров")
        assertEquals(listOf("Обломов. Роман" to "Иван Александрович Гончаров", "Обломов. Роман" to "Гончаров", "Обломов" to "Гончаров", "Обломов" to null), words())
        open.search("Степь", "Чехов, Антон")
        assertEquals(listOf("Степь" to "Чехов, Антон", "Степь" to "Чехов", "Степь" to null), words())
        open.search("", "А. П. Чехов")
        assertEquals(listOf(null to "А. П. Чехов", null to "Чехов"), words())
        answer = """{"docs":[{"title":"Обломов","author_name":["Ива\u0301н Гончаро\u0301в","Emile\u0301 Zola"]}]}"""
        assertEquals(listOf("Иван Гончаров", "Emil\u00E9 Zola"), open.search("Обломов", "Иван Гончаров").single().authors)
        assertEquals("What was found at once is enough", 1, words().size)
    }

    @Test fun numbersAndPassagesAreAskedForInTheirOwnWay() {
        google.byIsbn("9780141439518")
        assertEquals("isbn:9780141439518", asked.last().first.getQueryParameter("q"))
        google.byPassage("он \"узнал\" теперь")
        assertEquals("\"он  узнал  теперь\"", asked.last().first.getQueryParameter("q"))
        answer = """{"docs":[]}"""
        open.byIsbn("9780141439518")
        assertEquals(setOf("isbn", "fields", "limit"), asked.last().first.queryParameterNames)
        assertEquals("Without words nobody is asked", emptyList<CatalogBook>(), google.byPassage(" "))
        assertEquals(3, asked.size)
    }

    @Test fun anotherAnswerIsAnError() {
        for (text in listOf("<html>Too many requests</html>", "")) {
            answer = text
            for (catalog in listOf(open, google)) assertThrows(text, IOException::class.java) { catalog.search("A", "") }
        }
        answer = """{"docs":7}"""
        assertThrows(IOException::class.java) { open.search("A", "") }
    }
}
