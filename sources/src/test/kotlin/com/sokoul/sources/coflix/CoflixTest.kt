package com.sokoul.sources.coflix

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** Coflix's search as it answered on 2026-11-27: folded words only, French titles with en dashes, a year badge. */
class CoflixTest {
    @Test fun searchWordsAreFoldedAndFreeOfPunctuation() {
        assertEquals("Dune Deuxieme partie", CoflixSite.searchText("Dune : Deuxième partie"))
        assertEquals("Dune Part Two", CoflixSite.searchText("Dune: Part Two"))
        assertEquals("Vice Versa 2", CoflixSite.searchText("Vice-Versa 2"))
        assertEquals("Le Comte de Monte Cristo", CoflixSite.searchText("Le Comte de Monte-Cristo"))
        assertEquals("Mission Impossible Dead Reckoning Partie 1", CoflixSite.searchText("Mission : Impossible – Dead Reckoning Partie 1"))
        assertEquals("L homme de l interieur", CoflixSite.searchText("L’homme de l’intérieur"))
        assertEquals("Coeur de pirate", CoflixSite.searchText("Cœur de pirate"))
        assertNull(CoflixSite.searchText("기생충"))
        assertNull(CoflixSite.searchText(" : "))
    }

    @Test fun aTitleHeadIsWhatComesBeforeItsSubtitle() {
        assertEquals("Dune", CoflixSite.headOf("Dune: Part Two"))
        assertEquals("Mission", CoflixSite.headOf("Mission: Impossible - Dead Reckoning Part One"))
        assertEquals("Dune", CoflixSite.headOf("Dune – Deuxième partie"))
        assertNull(CoflixSite.headOf("Inception"))
        assertNull(CoflixSite.headOf("Vice-Versa 2"))
        assertNull(CoflixSite.headOf("M: Le maudit"))
    }

    private fun card(title: String, slug: String, year: Int?) = CoflixSite.Card(title, "https://coflix.test/film/$slug/", year, null, "movies")

    @Test fun trickyTitlesMatchTheirCard() {
        val dune = listOf(card("Dune", "dune", 2021), card("Dune – Première partie", "dune-premiere", 2021), card("Dune – Deuxième partie", "dune-deuxieme-partie", 2024))
        assertEquals("dune-deuxieme-partie", CoflixSite.matches(dune, "Dune : Deuxième partie", "movie", 2024).first().first.url.split('/')[4])
        val viceVersa = listOf(card("Vice-versa", "vice-versa", 2015), card("Vice-Versa 2", "vice-versa-2", 2024))
        assertEquals(listOf("https://coflix.test/film/vice-versa-2/"), CoflixSite.matches(viceVersa, "Vice-Versa 2", "movie", 2024).map { it.first.url })
        val cristo = listOf(card("La Vengeance de Monte Cristo", "la-vengeance-de-monte-cristo", 2002), card("Le Comte de Monte-Cristo", "le-comte-de-monte-cristo", 2024))
        assertEquals(listOf("https://coflix.test/film/le-comte-de-monte-cristo/"), CoflixSite.matches(cristo, "Le Comte de Monte-Cristo", "movie", 2024).map { it.first.url })
        val mission = listOf(card("Mission : Impossible – The Final Reckoning", "final", 2025), card("Mission : Impossible – Dead Reckoning Partie 1", "dead-reckoning", 2023))
        assertEquals(listOf("https://coflix.test/film/dead-reckoning/"), CoflixSite.matches(mission, "Mission : Impossible - Dead Reckoning Partie 1", "movie", 2023).map { it.first.url })
    }

    @Test fun aYearOffByOneStillMatchesButAnExactYearWins() {
        val cards = listOf(card("Le Comte de Monte-Cristo", "old", 2002), card("Le Comte de Monte-Cristo", "new", 2025))
        assertEquals(listOf("https://coflix.test/film/new/"), CoflixSite.matches(cards, "Le Comte de Monte-Cristo", "movie", 2024).map { it.first.url })
        val exact = cards + card("Le Comte de Monte-Cristo", "exact", 2024)
        assertEquals(listOf("https://coflix.test/film/exact/"), CoflixSite.matches(exact, "Le Comte de Monte-Cristo", "movie", 2024).map { it.first.url })
        assertTrue(CoflixSite.matches(cards, "Le Comte de Monte-Cristo", "movie", 2010).isEmpty())
    }

    @Test fun duneTwoIsFoundThroughItsFoldedFrenchTitle() = runTest {
        val searches = Collections.synchronizedList(mutableListOf<String>())
        val site = MockWebServer()
        site.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(404)
                val base = url.newBuilder().encodedPath("/").query(null).build().toString().trimEnd('/')
                url.queryParameter("s")?.let { words ->
                    searches += words
                    // Like the live site: an accented or punctuated word finds nothing.
                    if (words != "Dune Deuxieme partie") return MockResponse().setBody("<p>Aucun résultat</p>")
                    return MockResponse().setBody("""<div class="md-manga-card"><a href="$base/film/dune-deuxieme-partie/"><img src="//image.tmdb.org/t/p/w342/poster2.jpg"></a>
                        <span class="md-card-badge year">2024</span><p class="md-manga-card-name">Dune &#8211; Deuxième partie</p></div>""")
                }
                return when (url.encodedPath) {
                    "/film/dune-deuxieme-partie/" -> MockResponse().setBody("""<script>var cfServers = [{"embed_url":"$base/embed.php?id=1","idioma":"Autre"}];</script>""")
                    "/embed.php" -> {
                        val code = java.util.Base64.getEncoder().encodeToString("https://uqload.cx/embed-fake1.html".toByteArray())
                        MockResponse().setBody("""<ul><li onclick="showVideo('$code')"><span>HD</span><p>Uqload / French</p></li></ul>""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        site.start()
        try {
            val coflix = Coflix(
                OkHttpClient(),
                tmdb = { _, _, language ->
                    if (language == "fr-FR") TmdbClient.NamesAndImages("Dune : Deuxième partie", "Dune: Part Two", 2024, setOf("/poster2.jpg"))
                    else TmdbClient.NamesAndImages("Dune: Part Two", "Dune: Part Two", 2024, setOf("/poster1.jpg"))
                },
                site = site.url("/").toString().trimEnd('/'),
                dns = Dns.SYSTEM,
            )
            val found = coflix.find(SourceQuery("movie", 693134)) as SourceResult.Found
            assertEquals(listOf("https://uqload.cx/embed-fake1.html"), found.links.map { it.url })
            assertEquals(listOf("Dune Part Two", "Dune Deuxieme partie"), searches.toList())
        } finally { site.shutdown() }
    }

    @Test fun whenNoFullTitleMatchesTheHeadIsAskedOnce() = runTest {
        val searches = Collections.synchronizedList(mutableListOf<String>())
        val site = MockWebServer()
        site.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                request.requestUrl?.queryParameter("s")?.let { searches += it }
                return MockResponse().setBody("<p>Aucun résultat</p>")
            }
        }
        site.start()
        try {
            val coflix = Coflix(
                OkHttpClient(),
                tmdb = { _, _, _ -> TmdbClient.NamesAndImages("Dune: Part Two", "Dune: Part Two", 2024, emptySet()) },
                site = site.url("/").toString().trimEnd('/'),
                dns = Dns.SYSTEM,
            )
            assertEquals(SourceResult.NotFound, coflix.find(SourceQuery("movie", 693134)))
            assertEquals(listOf("Dune Part Two", "Dune"), searches.toList())
        } finally { site.shutdown() }
    }
}
