package com.sokoul.sources.omega

import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OmegaTest {
    private val base = "https://frenchcloud.cam"

    private val film = """
        <div class="_player"></div>
        <ul class="_source_list">
          <li class="fullhd" data-link="https://uqload.net/embed-abc.html">Uqload</li>
          <li data-link="//voe.sx/e/xyz">Voe</li>
          <li data-link="/film/123/trailer">Trailer</li>
          <li data-link="javascript:void(0)">Bad</li>
        </ul>
        <ul class="_player-mirrors"><li data-link="https://uqload.net/embed-abc.html">dup</li></ul>"""

    private val serial = """
        <div class="_root">
          <span class="_stab" data-season="a">Saison 1</span><span class="_stab" data-season="b">Saison 2</span>
          <div class="_grp" data-season="a"><div class="_ep" data-link="https://s1.host/e1" data-label="S01E01"></div></div>
          <div class="_grp" data-season="b">
            <div class="_ep" data-link="https://vf.host/e3" data-label="S02E03"><span class="_ept">Retour</span></div>
            <div class="_ep" data-link="https://vo.host/e3" data-label="S02E03 VOSTFR"></div>
            <div class="_ep" data-link="https://vf.host/e13" data-label="S02E13"></div>
            <div class="_ep" data-link="https://vf.host/e4"><span class="_epn">Épisode 4</span></div>
          </div>
        </div>"""

    @Test fun a_film_page_gives_each_player_once_with_fullhd_as_1080p() {
        val links = OmegaSite.movieLinks("Omega", film, base)
        assertEquals(listOf("https://uqload.net/embed-abc.html", "https://voe.sx/e/xyz"), links.map { it.url })
        assertEquals("1080p", links[0].quality)
        assertEquals(null, links[1].quality)
        assertEquals("uqload.net", links[0].name)
        assertTrue(links.all { it.source == "Omega" && it.format == LinkFormat.Embed })
    }

    @Test fun a_page_without_player_gives_nothing() {
        assertTrue(OmegaSite.movieLinks("Omega", "<html>Not found</html>", base).isEmpty())
    }

    @Test fun a_series_episode_by_season_tab_and_label() {
        val links = OmegaSite.episodeLinks("Omega", serial, base, 2, 3)
        assertEquals(listOf("https://vf.host/e3", "https://vo.host/e3"), links.map { it.url })
        assertEquals(AudioLanguage.VF, links[0].language)
        assertEquals(AudioLanguage.VOSTFR, links[1].language)
        assertEquals(listOf("https://vf.host/e4"), OmegaSite.episodeLinks("Omega", serial, base, 2, 4).map { it.url })
        assertTrue(OmegaSite.episodeLinks("Omega", serial, base, 3, 1).isEmpty())
    }

    @Test fun find_asks_the_imdb_page_and_never_returns_frenchclouds_own_pages() = runTest {
        val site = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/film/1375666" -> MockResponse().setBody(film.replace("/film/123/trailer", "${url("/")}own"))
                    else -> MockResponse().setResponseCode(404)
                }
            }
            start()
        }
        try {
            val cloud = site.url("/").toString().trimEnd('/')
            val omega = Omega(OkHttpClient(), { _, id -> if (id == 27205) "tt1375666" else null }, cloud, okhttp3.Dns.SYSTEM)
            val found = omega.find(SourceQuery("movie", 27205)) as SourceResult.Found
            assertEquals(2, found.links.size)
            assertTrue(found.links.none { it.url.startsWith(cloud) })
            assertTrue(omega.find(SourceQuery("movie", 1)) is SourceResult.NotFound)
        } finally { site.shutdown() }
    }
}
