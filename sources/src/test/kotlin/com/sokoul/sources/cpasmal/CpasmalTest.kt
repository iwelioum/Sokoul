package com.sokoul.sources.cpasmal

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CpasmalTest {
    private fun thumb(href: String, title: String, year: String, kind: String) =
        """<div class="thumb"><a class="th-img" href="$href"></a><span class="th-$kind"></span>
           <div class="th-desc"><span class="th-capt">$title</span><span class="th-year">$year</span></div></div>"""

    private val results = thumb("/films/1-dune.html", "Dune (1984)", "1984", "Film") +
        thumb("/films/2-dune.html", "Dune", "2021", "Film") +
        thumb("/series/3-dune-prophecy.html", "Dune: Prophecy", "2024", "Serie")

    @Test fun the_year_decides_between_two_equal_titles_and_the_kind_is_kept() {
        assertEquals("https://c.test/films/2-dune.html", CpasmalSite.best(results, "https://c.test", "Dune", "2021", "movie")?.url)
        assertEquals("https://c.test/films/1-dune.html", CpasmalSite.best(results, "https://c.test", "Dune", "1984", "movie")?.url)
        assertEquals("https://c.test/series/3-dune-prophecy.html", CpasmalSite.best(results, "https://c.test", "Dune : Prophecy", "2024", "tv")?.url)
        assertNull(CpasmalSite.best(results, "https://c.test", "Arrival", "2016", "movie"))
    }

    @Test fun the_players_calls_and_their_iframe() {
        val film = """<div class="liens-c"><div class="lien" onclick="getxfield('12', 'lien_vf', 'tok')"></div>
            <div class="lien" onclick="getxfield('12', 'lien_vostfr', 'tok')"></div><div class="lien" onclick="other()"></div></div>"""
        assertEquals(listOf(false, true), CpasmalSite.movieCalls(film).map { it.vostfr })
        val ep = """<div class="liens-c"><div class="lien" onclick="getxfield(this, '77', 'voe_vf', 'serial')"></div>
            <div class="lien" onclick="getxfield(this, '77', 'trailer', 'serial')"></div>
            <div class="lien" onclick="playEpisode(this, '78', 'uqload_vostfr')"></div></div>"""
        val calls = CpasmalSite.episodeCalls(ep)
        assertEquals(listOf("voe_vf" to true, "uqload_vostfr" to false), calls.map { it.xfield to it.redirect })
        assertEquals("https://voe.sx/e/1", CpasmalSite.iframeSrc("""<iframe src="//voe.sx/e/1"></iframe>"""))
        assertNull(CpasmalSite.iframeSrc("""<iframe src="javascript:x"></iframe>"""))
        assertEquals("https://c.test/s/saison-2/5-episode.html", CpasmalSite.episodeUrl("https://c.test/s/saison-2.html", 5))
    }

    @Test fun voe_and_uqload_go_first() {
        fun l(u: String) = SourceLink("Cpasmal", u, u, null, null, LinkFormat.Embed)
        val sorted = CpasmalSite.sortByPriority(listOf(l("https://vidmoly.to/a"), l("https://uqload.net/b"), l("https://voe.sx/c"), l("https://voe.sx/c")))
        assertEquals(listOf("https://voe.sx/c", "https://uqload.net/b", "https://vidmoly.to/a"), sorted.map { it.url })
    }

    @Test fun find_a_film_through_search_page_and_ajax() = runTest {
        val site = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    request.method == "POST" && request.path == "/index.php" -> MockResponse().setBody(results)
                    request.path == "/films/2-dune.html" -> MockResponse().setBody(
                        """<div class="liens-c"><div class="lien" onclick="getxfield('2', 'lien_vf', 't1')"></div>
                           <div class="lien" onclick="getxfield('2', 'lien_vostfr', 't2')"></div></div>""")
                    request.path == "/engine/ajax/getxfield.php?id=2&xfield=lien_vf&token=t1" -> MockResponse().setBody("""<iframe src="https://vidmoly.to/embed-vf.html"></iframe>""")
                    request.path == "/engine/ajax/getxfield.php?id=2&xfield=lien_vostfr&token=t2" -> MockResponse().setBody("""<iframe src="https://voe.sx/e/vo"></iframe>""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
            start()
        }
        try {
            val base = site.url("/").toString().trimEnd('/')
            val cpasmal = Cpasmal(OkHttpClient(), { _, _, _ -> TmdbClient.NamesAndImages("Dune", "Dune", 2021, emptySet()) }, base, okhttp3.Dns.SYSTEM)
            val links = (cpasmal.find(SourceQuery("movie", 438631)) as SourceResult.Found).links
            assertEquals(listOf("https://voe.sx/e/vo", "https://vidmoly.to/embed-vf.html"), links.map { it.url })
            assertEquals(listOf(AudioLanguage.VOSTFR, AudioLanguage.VF), links.map { it.language })
            assertEquals(listOf("Cpasmal", "Cpasmal"), links.map { it.source })
        } finally { site.shutdown() }
    }
}
