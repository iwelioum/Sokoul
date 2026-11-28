package com.sokoul.sources.purstream

import com.sokoul.iptv.data.net.TmdbClient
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PurStream: the work recognised by a TMDB image, then its streams as typed links. */
class PurStreamTest {
    private fun site(apiCode: Int = 200, status: String? = null, page: String? = null) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/status" -> status?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
                request.path.orEmpty().startsWith("/down/") -> MockResponse().setResponseCode(503)
                apiCode != 200 -> MockResponse().setResponseCode(apiCode)
                page != null -> MockResponse().setBody(page)
                else -> when (request.path) {
                    "/api/v1/search-bar/search/Inception" -> MockResponse().setBody(
                        """{"type":"success","data":{"items":{"movies":{"items":[
                            {"id":11,"type":"movie","title":"Inception (other)","large_poster_path":"https://img.test/w500/other.jpg"},
                            {"id":2458,"type":"movie","title":"Inception","large_poster_path":"https://img.test/w500/aej3.jpg?x=1"}]}}}}""")
                    "/api/v1/stream/2458" -> MockResponse().setBody(
                        """{"type":"success","data":{"items":{"sources":[{"stream_url":"https://cdn.test/movies/27205/master.m3u8","source_name":"pulse | 1080p | MULTI","format":"m3u8"}]}}}""")
                    "/api/v1/search-bar/search/The%20Handmaid%27s%20Tale" -> MockResponse().setBody(
                        """{"type":"success","data":{"items":{"movies":{"items":[{"id":77,"type":"tv","title":"The Handmaid's Tale","wallpaper_poster_path":"https://img.test/hm.jpg"}]}}}}""")
                    "/api/v1/stream/77/episode?season=4&episode=6" -> MockResponse().setBody(
                        """{"type":"success","data":{"items":{"sources":[{"stream_url":"https://cdn.test/tv/77/4/6/master.m3u8","source_name":"pulse | 1080p | MULTI","format":"m3u8"}]}}}""")
                    "/api/v1/search-bar/search/Intouchables" -> MockResponse().setBody(
                        """{"type":"success","data":{"items":{"movies":{"items":[
                            {"id":5,"type":"tv","title":"Intouchables","release_date":"2011-01-01 00:00:00"},
                            {"id":6,"type":"movie","title":"Intouchables","release_date":"2011-11-02 00:00:00","large_poster_path":"https://img.test/w500/fr-only.jpg"}]}}}}""")
                    "/api/v1/stream/6" -> MockResponse().setBody(
                        """{"type":"success","data":{"items":{"sources":[{"stream_url":"https://cdn.test/movies/77338/master.m3u8","source_name":"pulse | 1080p | VF","format":"m3u8"}]}}}""")
                    "/api/v1/search-bar/search/Dune" -> MockResponse().setBody(
                        """{"type":"success","data":{"items":{"movies":{"items":[
                            {"id":8,"type":"movie","title":"Dune","release_date":"2021-09-15 00:00:00"},
                            {"id":9,"type":"movie","title":"Dune","release_date":"2021-10-01 00:00:00"}]}}}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        start()
    }

    private fun source(
        site: MockWebServer,
        images: Set<String>,
        title: String = "Inception",
        year: Int? = null,
        apiOf: (String) -> String? = { PurStream.apiBaseOf(it) },
    ) = PurStream(
        OkHttpClient(),
        tmdb = { kind, _ -> TmdbClient.NamesAndImages(if (kind == "movie") title else "The Handmaid's Tale", null, year, images) },
        statusUrl = site.url("/status").toString(),
        fallbackApi = site.url("/api/v1").toString(),
        apiOf = apiOf,
    )

    private val inception = SourceQuery("movie", 27205)

    @Test fun theFilmIsTheResultWithATmdbImageAndItsStreamsAreTypedLinks() = runTest {
        val site = site()
        try {
            val link = (source(site, setOf("/aej3.jpg")).find(inception) as SourceResult.Found).links.single()
            assertEquals("https://cdn.test/movies/27205/master.m3u8", link.url)
            assertEquals(LinkFormat.Hls, link.format)
            assertEquals("PurStream", link.source)
            assertEquals("pulse | 1080p | MULTI", link.name)
            // The CDN wants the site of the day as Referer (the site behind the API host in use, here the fallback) and
            // refuses some libraries' default agents with a 403: the link carries Sokoul's own media-player agent.
            assertEquals("https://${site.url("/").host}/", link.headers["Referer"])
            assertEquals(PurStream.MEDIA_USER_AGENT, link.headers["User-Agent"])
        } finally { site.shutdown() }
    }

    @Test fun anEpisodeAsksItsSeasonAndNumber() = runTest {
        val site = site()
        try {
            val result = source(site, setOf("/hm.jpg")).find(SourceQuery("tv", 69478, 4, 6)) as SourceResult.Found
            assertEquals(listOf("https://cdn.test/tv/77/4/6/master.m3u8"), result.links.map { it.url })
        } finally { site.shutdown() }
    }

    @Test fun anEpisodeWithoutItsNumberIsNotAsked() = runTest {
        val site = site()
        try {
            assertEquals(SourceResult.NotFound, source(site, setOf("/hm.jpg")).find(SourceQuery("tv", 69478, 4, null)))
            assertEquals(0, site.requestCount)
        } finally { site.shutdown() }
    }

    @Test fun withoutAMatchingImageTheSiteHasNoSuchWork() = runTest {
        val site = site()
        try {
            assertEquals(SourceResult.NotFound, source(site, setOf("/unrelated.jpg")).find(inception))
        } finally { site.shutdown() }
    }

    @Test fun withoutATmdbImageTheOneResultOfTheSameKindTitleAndYearIsTheWork() = runTest {
        val site = site()
        try {
            val result = source(site, setOf("/unrelated.jpg"), title = "Intouchables", year = 2012).find(SourceQuery("movie", 77338))
            assertEquals(listOf("https://cdn.test/movies/77338/master.m3u8"), (result as SourceResult.Found).links.map { it.url })
        } finally { site.shutdown() }
    }

    @Test fun twoResultsWithTheSameTitleAndYearAreNoMatch() = runTest {
        val site = site()
        try {
            assertEquals(SourceResult.NotFound, source(site, setOf("/unrelated.jpg"), title = "Dune", year = 2021).find(SourceQuery("movie", 438631)))
        } finally { site.shutdown() }
    }

    @Test fun aRefusingApiIsBlockedNotAbsent() = runTest {
        val site = site(apiCode = 403)
        try {
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), source(site, setOf("/aej3.jpg")).find(inception))
        } finally { site.shutdown() }
    }

    @Test fun aPageInPlaceOfTheApisJsonIsBlocked() = runTest {
        val site = site(page = "<!DOCTYPE html><title>Attention Required! | Cloudflare</title>")
        try {
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), source(site, setOf("/aej3.jpg")).find(inception))
        } finally { site.shutdown() }
    }

    @Test fun anUnreachableApiIsANetworkFailure() = runTest {
        val site = site()
        val source = source(site, setOf("/aej3.jpg"))
        site.shutdown()
        assertEquals(SourceResult.Unavailable(SourceResult.NETWORK), source.find(inception))
    }

    @Test fun anUnreachableApiFromTheStatusPageFallsBackToTheKnownApi() = runTest {
        // The status page names a site whose API fails (503): the known API answers instead.
        val site = site(status = """{"domain":"purstream.vc","status":"ok"}""")
        try {
            val seen = ArrayList<String>()
            val source = source(site, setOf("/aej3.jpg"), apiOf = { seen += it; site.url("/down/api/v1").toString() })
            val link = (source.find(inception) as SourceResult.Found).links.single()
            assertEquals(listOf("purstream.vc"), seen)
            assertEquals("https://cdn.test/movies/27205/master.m3u8", link.url)
            assertEquals("https://${site.url("/").host}/", link.headers["Referer"])
        } finally { site.shutdown() }
    }

    @Test fun theStatusPageOnlyNamesPurStreamSitesOverHttps() {
        assertEquals("https://api.purstream.vc/api/v1", PurStream.apiBaseOf("purstream.vc"))
        assertEquals("https://api.purstream.vc/api/v1", PurStream.apiBaseOf("https://purstream.vc/"))
        assertEquals("https://api.purstream.vc/api/v1", PurStream.apiBaseOf("api.purstream.vc"))
        assertNull(PurStream.apiBaseOf("http://purstream.vc"))
        assertNull(PurStream.apiBaseOf("evil.example"))
        assertNull(PurStream.apiBaseOf("purstream.vc.evil.example"))
        assertNull(PurStream.apiBaseOf("purstream.vc/../x"))
        assertNull(PurStream.apiBaseOf("user@purstream.vc"))
        assertNull(PurStream.apiBaseOf(""))
    }
}
