package com.sokoul.sources.swiftflow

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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SwiftFlow: the partner key is in every API address; no link, name or quality handed on may contain it. */
class SwiftFlowTest {
    private val key = "k3yTEST"

    private fun server(playerHtml: String = "") = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if ("api_key=$key" !in path) return MockResponse().setResponseCode(403)
                return when {
                    "route=movies/27205/player" in path -> MockResponse().setBody(playerHtml)
                    "route=movies/27205" in path -> MockResponse().setBody(
                        """{"success":true,"data":{"title":"Inception","sources":[
                            {"language":"VF","quality":"1080p","size":"2.1 GB","url":"https://media.test/inception.mp4"},
                            {"language":"VF","quality":"Unknown","url":"https://media.test/hls/inception.m3u8"}]}}""")
                    "route=movies/550/player" in path -> MockResponse().setBody(playerHtml)
                    "route=movies/550" in path -> MockResponse().setBody(
                        """{"success":true,"data":{"sources":[{"language":"VOSTFR","quality":"720p"}]}}""")
                    "route=series/1399/player" in path && "season=2&episode=5" in path -> MockResponse().setBody(playerHtml)
                    "route=series/1399" in path -> MockResponse().setBody(
                        """{"success":true,"data":{"seasons":[{"season":"S02","episodes":[{"episode_number":5,"language":"VOSTFR","quality":"1080p"},{"episode_number":"6","url":"https://media.test/got/s2e6.mp4"}]}]}}""")
                    else -> MockResponse().setResponseCode(404).setBody("""{"success":false}""")
                }
            }
        }
        start()
    }

    private fun source(site: MockWebServer, base: String? = null, apiKey: String = key) =
        SwiftFlow(OkHttpClient(), { base ?: site.url("/").toString() }, { apiKey }, okhttp3.Dns.SYSTEM)

    @Test fun unconfigured_it_finds_nothing_without_asking() = runTest {
        val site = server()
        try {
            assertTrue(source(site, base = "").find(SourceQuery("movie", 27205)) is SourceResult.NotFound)
            assertTrue(source(site, apiKey = " ").find(SourceQuery("movie", 27205)) is SourceResult.NotFound)
            assertEquals(0, site.requestCount)
        } finally { site.shutdown() }
    }

    @Test fun the_api_media_files_are_the_links_and_never_the_keyed_player() = runTest {
        val site = server()
        try {
            val links = (source(site).find(SourceQuery("movie", 27205)) as SourceResult.Found).links
            assertEquals(listOf("https://media.test/inception.mp4", "https://media.test/hls/inception.m3u8"), links.map { it.url })
            assertEquals(LinkFormat.File, links[0].format)
            assertEquals(LinkFormat.Hls, links[1].format)
            assertEquals("1080p · 2.1 GB", links[0].name)
            assertEquals("1080p", links[0].quality)
            assertEquals(null, links[1].quality)
            assertEquals("SwiftFlow", links[1].name)
            assertTrue(links.all { it.source == "SwiftFlow" && key !in it.url + it.name + it.quality })
        } finally { site.shutdown() }
    }

    @Test fun without_files_the_player_page_gives_what_it_plays() = runTest {
        val page = """<html><body>
            <iframe src="https://vidhost.test/embed/abc"></iframe>
            <iframe src="/api/v1/index.php?route=movies/550/player&api_key=$key"></iframe>
            <script>var player = new Playerjs({file:"https:\/\/cdn.test\/fc\/master.m3u8?t=1"});</script>
            </body></html>"""
        val site = server(page)
        try {
            val links = (source(site).find(SourceQuery("movie", 550)) as SourceResult.Found).links
            assertEquals(listOf("https://cdn.test/fc/master.m3u8?t=1", "https://vidhost.test/embed/abc"), links.map { it.url })
            assertEquals(LinkFormat.Hls, links[0].format)
            assertEquals(LinkFormat.Embed, links[1].format)
            assertEquals("vidhost.test", links[1].name)
            assertTrue(links.all { it.language == AudioLanguage.VOSTFR && it.quality == "720p" })
            assertTrue(links.none { key in it.url || "api_key" in it.url })
        } finally { site.shutdown() }
    }

    @Test fun a_player_page_with_nothing_but_itself_gives_nothing() = runTest {
        val site = server("""<iframe src="/api/v1/index.php?route=movies/550/player&api_key=$key"></iframe>""")
        try {
            assertTrue(source(site).find(SourceQuery("movie", 550)) is SourceResult.NotFound)
        } finally { site.shutdown() }
    }

    @Test fun a_series_episode_by_season_S02_and_number() = runTest {
        val site = server("""<video><source src="https://cdn.test/got/s2e5.mp4" type="video/mp4"></video>""")
        try {
            val e5 = (source(site).find(SourceQuery("tv", 1399, 2, 5)) as SourceResult.Found).links.single()
            assertEquals("https://cdn.test/got/s2e5.mp4", e5.url)
            assertEquals(AudioLanguage.VOSTFR, e5.language)
            val e6 = (source(site).find(SourceQuery("tv", 1399, 2, 6)) as SourceResult.Found).links.single()
            assertEquals("https://media.test/got/s2e6.mp4", e6.url)
            assertTrue(source(site).find(SourceQuery("tv", 1399, 3, 1)) is SourceResult.NotFound)
        } finally { site.shutdown() }
    }

    @Test fun a_refused_key_is_unavailable_not_absent() = runTest {
        val site = server()
        try {
            assertTrue(source(site, apiKey = "wrong").find(SourceQuery("movie", 27205)) is SourceResult.Unavailable)
        } finally { site.shutdown() }
    }

    @Test fun safe_refuses_any_address_with_the_key() {
        assertFalse(SwiftFlowSite.safe("https://x.test/a?api_key=zz", key))
        assertFalse(SwiftFlowSite.safe("https://x.test/$key/a.mp4", key))
        assertTrue(SwiftFlowSite.safe("https://x.test/a.mp4", key))
    }
}
