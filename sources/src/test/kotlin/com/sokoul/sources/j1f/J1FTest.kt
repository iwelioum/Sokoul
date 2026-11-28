package com.sokoul.sources.j1f

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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

class J1FTest {
    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())
    private fun script(js: String) = """<script src="data:text/javascript;base64,${b64(js)}"></script>"""

    private val servers = """[
        {"url":"${b64("https://uqload.net/embed-1.html")}","label":"VF","source":"uqload"},
        {"url":"https://vidmoly.to/embed-2.html","label":"VOSTFR","source":"vidmoly"},
        {"url":"https://frembed.pro/x","label":"VF","source":"frembed"},
        {"url":"https://ezplayer.test/x","label":"VF","source":"ez"},
        {"url":{"nested":true},"label":"VF"},
        {"url":"not-base64-nor-url","label":"VF"}]"""

    @Test fun servers_become_players_without_the_dropped_hosts_and_never_throw() {
        val links = J1FSite.linksFromServers("J1F", Json.parseToJsonElement(servers) as JsonArray)
        assertEquals(listOf("https://uqload.net/embed-1.html", "https://vidmoly.to/embed-2.html"), links.map { it.url })
        assertEquals(listOf(AudioLanguage.VF, AudioLanguage.VOSTFR), links.map { it.language })
    }

    @Test fun the_go_page_the_nonce_and_the_stale_nonce() {
        assertEquals("https://1j1f.test", J1FSite.targetBase("""var TARGET_URL = "https:\/\/1j1f.test\/";"""))
        assertNull(J1FSite.targetBase("nothing"))
        assertEquals("abc123", J1FSite.nonce(script("""var dtGonza = {"api":"/wp-json/dooplay/search/","nonce":"abc123"};""")))
        assertTrue(J1FSite.staleNonce("""{"error":"no_verify_nonce"}"""))
    }

    @Test fun the_search_result_by_kind_title_and_slug() {
        val body = """{"1":{"url":"https://1j1f.test/films/inception-2010/","title":"Inception","extra":{"date":"2010"}},
            "2":{"url":"https://1j1f.test/tvshows/inception-the-series/","title":"Inception &amp; co"},
            "3":"junk"}"""
        val results = J1FSite.searchResults(body)
        assertEquals(2, results.size)
        assertEquals(2010, results[0].year)
        assertEquals("https://1j1f.test/films/inception-2010/", J1FSite.pickBest(results, "movie", listOf("Inception")))
        assertNull(J1FSite.pickBest(results, "movie", listOf("Interstellar")))
        assertTrue(J1FSite.searchResults("""{"error":"x"}""").isEmpty())
    }

    @Test fun find_follows_go_search_page_and_season() = runTest {
        val site = MockWebServer()
        site.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val root = site.url("/").toString().trimEnd('/')
                val path = request.path.orEmpty()
                return when {
                    path == "/go/" -> MockResponse().setBody("""TARGET_URL = "$root/";""")
                    path == "/" -> MockResponse().setBody(script("""x={"search":"dooplay/search","nonce":"n0nce"}"""))
                    path.startsWith("/wp-json/dooplay/search/") && "nonce=n0nce" in path && "Dark" in path ->
                        MockResponse().setBody("""{"9":{"url":"$root/tvshows/dark/","title":"Dark"}}""")
                    path == "/tvshows/dark/" -> MockResponse().setBody("""<a href="/saisons/dark-saison-1/">S1</a><a href="/saisons/dark-saison-2/">S2</a>""")
                    path == "/saisons/dark-saison-2/" -> MockResponse().setBody(script(
                        """var j1fEpsData = [{"num":"1","servers":[]},{"num":"4","servers":[{"url":"https://uqload.net/embed-d24.html","label":"VF"}]}];"""))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        site.start()
        try {
            val j1f = J1F(OkHttpClient(), { _, _, _ -> TmdbClient.NamesAndImages("Dark", "Dark", 2017, emptySet()) }, site.url("/go/").toString(), okhttp3.Dns.SYSTEM)
            val link = (j1f.find(SourceQuery("tv", 70523, 2, 4)) as SourceResult.Found).links.single()
            assertEquals("https://uqload.net/embed-d24.html", link.url)
            assertEquals("J1F", link.source)
            assertEquals("uqload.net", link.name)
            assertTrue(j1f.find(SourceQuery("tv", 70523, 2, 1)) is SourceResult.NotFound)
        } finally { site.shutdown() }
    }
}
