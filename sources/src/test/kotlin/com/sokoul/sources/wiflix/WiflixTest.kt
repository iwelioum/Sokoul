package com.sokoul.sources.wiflix

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.iptv.domain.AudioLanguage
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class WiflixTest {
    private fun rot13(s: String) = s.map { c ->
        when (c) { in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26; in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26; else -> c }
    }.joinToString("")
    private fun dataV(url: String) = Base64.getEncoder().encodeToString(rot13(url).toByteArray())

    @Test fun data_v_is_base64_of_rot13_or_an_address_as_is() {
        assertEquals("https://voe.sx/e/abc", WiflixSite.decodeStream(dataV("https://voe.sx/e/abc")))
        assertEquals("https://x.test/a", WiflixSite.decodeStream("//x.test/a"))
        assertNull(WiflixSite.decodeStream("%%%"))
        assertNull(WiflixSite.decodeStream(""))
    }

    @Test fun aliases_go_back_to_known_hosts() {
        assertEquals("https://oneupload.net/embed-zz9.html", WiflixSite.processUrl("https://tipfly.xyz/em-12-zz9", ""))
        assertEquals("https://voe.sx/e/1", WiflixSite.processUrl("https://jilliandescribecompany.com/e/1", ""))
    }

    private val search = """
        <div class="mov"><a class="mov-t" href="/serie-en-streaming/2-black-mirror-saison-2.html">Black Mirror Saison 2</a></div>
        <div class="mov"><a class="mov-t" href="/serie-en-streaming/1-black-mirror-saison-1.html">Black Mirror Saison 1</a></div>
        <div class="mov"><a class="mov-t" href="/film-en-streaming/3-black-mirror-bandersnatch.html">Black Mirror: Bandersnatch</a></div>
        <div id="no-results-rec"><div class="mov"><a class="mov-t" href="/serie-x.html">Black Mirror Saison 1</a></div></div>"""

    @Test fun the_search_keeps_the_kind_and_the_asked_season() {
        val s1 = WiflixSite.pick(search, "https://w.test", "Black Mirror Saison 1", isSeries = true)
        assertEquals("https://w.test/serie-en-streaming/1-black-mirror-saison-1.html", s1)
        assertEquals("https://w.test/serie-en-streaming/2-black-mirror-saison-2.html", WiflixSite.pick(search, "https://w.test", "Black Mirror Saison 2", true))
        assertEquals("https://w.test/film-en-streaming/3-black-mirror-bandersnatch.html", WiflixSite.pick(search, "https://w.test", "Black Mirror : Bandersnatch", false))
        assertNull(WiflixSite.pick(search, "https://w.test", "Severance Saison 1", true))
    }

    private fun seriesPage() = """
        <div class="ep1vf"><a data-v="${dataV("https://voe.sx/e/one")}"><span>Voe</span></a></div>
        <div class="ep2vf"><a data-v="${dataV("https://uqload.net/embed-two.html")}"><span>Uqload</span></a>
            <a onclick="loadVideo('https://up4fun.top/x')"><span>Up4fun</span></a></div>
        <div class="ep2vs"><a onclick="loadVideo('https://vidmoly.to/embed-vo.html')"><span>Vidmoly</span></a></div>"""

    @Test fun a_series_page_gives_the_episodes_players_vf_and_vostfr() {
        val links = WiflixSite.players("Wiflix", seriesPage(), "https://w.test/s.html", 2)
        assertEquals(listOf("https://uqload.net/embed-two.html", "https://vidmoly.to/embed-vo.html"), links.map { it.url })
        assertEquals(listOf(AudioLanguage.VF, AudioLanguage.VOSTFR), links.map { it.language })
        assertEquals(listOf("uqload.net", "vidmoly.to"), links.map { it.name })
        assertTrue(WiflixSite.players("Wiflix", seriesPage(), "https://w.test/s.html", 7).isEmpty())
    }

    @Test fun a_film_page_gives_its_tabs() {
        val page = """<div class="tabs-sel"><a data-v="${dataV("https://voe.sx/e/f")}"><span>Voe</span></a>
            <a onclick="loadVideo('https://vidmoly.to/embed-f.html')"><span>Vidmoly VOSTFR</span></a></div>"""
        val links = WiflixSite.players("Wiflix", page, "https://w.test/f.html", null)
        assertEquals(listOf(AudioLanguage.VF, AudioLanguage.VOSTFR), links.map { it.language })
    }

    @Test fun find_searches_then_reads_the_page_and_a_wall_is_unavailable() = runTest {
        var wall = false
        val site = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    wall -> MockResponse().setBody("<title>Just a moment...</title>")
                    request.method == "POST" && "story=Black+Mirror+Saison+1" in request.body.readUtf8() -> MockResponse().setBody(search)
                    request.path == "/serie-en-streaming/1-black-mirror-saison-1.html" ->
                        MockResponse().setBody(seriesPage().replace("ep1vf", "ep1vf").replace("ep2vf", "ep9vf"))
                    else -> MockResponse().setResponseCode(404)
                }
            }
            start()
        }
        try {
            val base = site.url("/").toString().trimEnd('/')
            val wiflix = Wiflix(OkHttpClient(), { _, _, _ -> TmdbClient.NamesAndImages("Black Mirror", "Black Mirror", 2011, emptySet()) }, base, dns = okhttp3.Dns.SYSTEM)
            val link = (wiflix.find(SourceQuery("tv", 42009, 1, 1)) as SourceResult.Found).links.single()
            assertEquals("https://voe.sx/e/one", link.url)
            assertEquals("Wiflix", link.source)
            wall = true
            assertTrue(Wiflix(OkHttpClient(), { _, _, _ -> TmdbClient.NamesAndImages("Severance", null, 2022, emptySet()) }, base, dns = okhttp3.Dns.SYSTEM)
                .find(SourceQuery("tv", 95396, 1, 1)) is SourceResult.Unavailable)
        } finally { site.shutdown() }
    }
}
