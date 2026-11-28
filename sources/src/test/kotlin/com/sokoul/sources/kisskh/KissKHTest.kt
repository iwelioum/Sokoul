package com.sokoul.sources.kisskh

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.LinkFormat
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KissKHTest {
    private fun catalogue() = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path?.startsWith("/api/DramaList/Search?") == true -> MockResponse().setBody(
                    """[{"id":12,"title":"Drama"}]""",
                )
                request.path == "/api/DramaList/Drama/12?isq=false" -> MockResponse().setBody(
                    """{"id":12,"title":"Drama","episodes":[{"id":991,"number":1},{"id":992,"number":2}]}""",
                )
                request.path?.startsWith("/api/DramaList/Episode/992.png?") == true -> MockResponse().setBody(
                    """{"Video":"https://cdn.example/episode.m3u8"}""",
                )
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private fun source(server: MockWebServer) = KissKH(
        OkHttpClient(),
        tmdb = { _, _, _ -> TmdbClient.NamesAndImages("Drama", "Drama", 2021, emptySet()) },
        site = server.url("/").toString().trimEnd('/'),
        embed = "https://player.example",
        algorithm = fakeAlgorithm(),
    )

    /** Fake key material whose fields have the same lengths as the approved algorithm's. */
    private fun fakeAlgorithm() = KissKHAlgorithm(
        keyHex = "00".repeat(16), ivHex = "11".repeat(16), fixedMarker = "mg3c3b04ba",
        appVersion = "0.0.00", platformVersion = 1000000, contextId = "c".repeat(32),
        environmentFields = List(6) { "testkh" },
    )

    @Test fun givesTheDirectMediaThenTheFramedPlayer() = runTest {
        val server = catalogue().also { it.start() }
        try {
            val result = source(server).find(SourceQuery("tv", 42, season = 1, episode = 2)) as SourceResult.Found
            val (direct, frame) = result.links
            assertEquals("https://cdn.example/episode.m3u8", direct.url)
            assertEquals(LinkFormat.Hls, direct.format)
            assertEquals("https://player.example/kisskh/992", frame.url)
            assertEquals(LinkFormat.Frame, frame.format)
            assertEquals("player.example", frame.name)
            // Search, the drama, then the signed episode request; the player page is the viewer's browser's to open.
            val requests = (0 until server.requestCount).map { server.takeRequest() }
            assertEquals(3, requests.size)
            assertTrue(requests[0].path!!.startsWith("/api/DramaList/Search?q=Drama"))
            assertEquals("/api/DramaList/Drama/12?isq=false", requests[1].path)
            assertTrue(requests[2].path!!.startsWith("/api/DramaList/Episode/992.png?"))
            assertTrue(requests[2].path!!.contains("kkey="))
            assertTrue(requests.all { it.getHeader("User-Agent") == "Sokoul-KissKH-Integration/1.0" })
        } finally {
            server.shutdown()
        }
    }

    @Test fun anEpisodeTheDramaDoesNotHaveIsNotFound() = runTest {
        val server = catalogue().also { it.start() }
        try {
            assertEquals(SourceResult.NotFound, source(server).find(SourceQuery("tv", 42, season = 1, episode = 7)))
        } finally {
            server.shutdown()
        }
    }

    @Test fun aProviderRefusalStopsWithoutAnotherTransport() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(403).setBody("Access denied"))
        server.start()
        try {
            val result = KissKH(
                OkHttpClient(),
                tmdb = { _, _, _ -> TmdbClient.NamesAndImages("Drama", null, 2021, emptySet()) },
                site = server.url("/").toString().trimEnd('/'),
            ).find(SourceQuery("tv", 42, season = 1, episode = 1))
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun signsEpisodeRequestsWithAStableFixedLengthValue() {
        val key = KissKHSite.computeKkey(991, fakeAlgorithm())
        assertTrue(key.matches(Regex("[0-9A-F]{256}")))
        assertEquals(key, KissKHSite.computeKkey(991, fakeAlgorithm()))
    }

    @Test fun thePlayerAddressMustBeAPlainHttpsOrigin() {
        val tmdb: suspend (String, Int, String) -> TmdbClient.NamesAndImages? = { _, _, _ -> null }
        listOf("http://player.example", "https://player.example/path", "https://player.example/?x=1").forEach { embed ->
            assertThrows(IllegalStateException::class.java) { KissKH(OkHttpClient(), tmdb, embed = embed) }
        }
        assertEquals("https://2ivdeo.buzz", KissKH.EMBED)
    }

    /** The site's listings as it gives them today: a dub without a season tag, a later season, decimal episode numbers. */
    private fun arcane() = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path?.startsWith("/api/DramaList/Search?") == true -> MockResponse().setBody(
                    """[{"id":30,"title":"Arcane (Dub)"},{"id":31,"title":"Arcane Season 2 (Dub)"},{"id":32,"title":"Arcane Legends (2019)"}]""",
                )
                request.path == "/api/DramaList/Drama/30?isq=false" -> MockResponse().setBody(
                    """{"id":30,"episodes":[{"id":402,"number":2.0,"sub":0},{"id":401,"number":1.0,"sub":0}]}""",
                )
                request.path == "/api/DramaList/Drama/31?isq=false" -> MockResponse().setBody(
                    """{"id":31,"episodes":[{"id":502,"number":2.0},{"id":501,"number":1.0},{"id":509,"number":1.5}]}""",
                )
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private fun arcaneSource(server: MockWebServer, dns: Dns? = null) = KissKH(
        OkHttpClient(),
        tmdb = { _, _, _ -> TmdbClient.NamesAndImages("Arcane", "Arcane", 2021, emptySet()) },
        site = server.url("/").toString().trimEnd('/'),
        embed = "https://player.example",
        algorithm = fakeAlgorithm(),
        dns = dns,
    )

    @Test fun readsDecimalEpisodeNumbersAndTakesAnUntaggedListingAsTheFirstSeason() = runTest {
        val server = arcane().also { it.start() }
        try {
            val result = arcaneSource(server).find(SourceQuery("tv", 94605, season = 1, episode = 2)) as SourceResult.Found
            // No media from the player API here (404): the framed player alone, for the first season's second episode.
            assertEquals(listOf("https://player.example/kisskh/402"), result.links.map { it.url })
            val paths = (0 until server.requestCount).map { server.takeRequest().path!! }
            assertFalse(paths.any { it.startsWith("/api/DramaList/Drama/31") })
        } finally {
            server.shutdown()
        }
    }

    @Test fun aLaterSeasonIsTheListingThatNamesIt() = runTest {
        val server = arcane().also { it.start() }
        try {
            val result = arcaneSource(server).find(SourceQuery("tv", 94605, season = 2, episode = 1)) as SourceResult.Found
            assertEquals(listOf("https://player.example/kisskh/501"), result.links.map { it.url })
            val paths = (0 until server.requestCount).map { server.takeRequest().path!! }
            assertFalse(paths.any { it.startsWith("/api/DramaList/Drama/30") })
            // A third season the site does not list is not found.
            assertEquals(SourceResult.NotFound, arcaneSource(server).find(SourceQuery("tv", 94605, season = 3, episode = 1)))
        } finally {
            server.shutdown()
        }
    }

    @Test fun usesTheResolverItIsGiven() = runTest {
        val server = arcane().also { it.start() }
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val dns = object : Dns {
            override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).also { asked += hostname }
        }
        try {
            val site = "http://localhost:${server.port}"
            val result = KissKH(
                OkHttpClient(),
                tmdb = { _, _, _ -> TmdbClient.NamesAndImages("Arcane", "Arcane", 2021, emptySet()) },
                site = site, embed = "https://player.example", algorithm = fakeAlgorithm(), dns = dns,
            ).find(SourceQuery("tv", 94605, season = 1, episode = 1))
            assertTrue(result is SourceResult.Found)
            assertTrue(asked.isNotEmpty() && asked.all { it == "localhost" })
        } finally {
            server.shutdown()
        }
    }

    @Test fun listingsAreJudgedByEachOfTheirNamesWithoutTheirTags() {
        assertEquals(1.0, KissKHSite.titleScore("Arcane", "Arcane (Dub)"), 0.0)
        assertEquals(1.0, KissKHSite.titleScore("Arcane", "Arcane Season 2 (Dub)"), 0.0)
        assertEquals(1.0, KissKHSite.titleScore("Crazy Love Game", "Game of True Love - Crazy Love Game"), 0.0)
        assertEquals(1.0, KissKHSite.titleScore("Bloody Game", "Bloody Game (2021)"), 0.0)
        assertTrue(KissKHSite.titleScore("Squid Game", "Go Go Squid!") < 0.68)
        assertEquals(2, KissKHSite.seasonOf("Bloody Game Season 2"))
        assertEquals(null, KissKHSite.seasonOf("Arcane (Dub)"))
        assertEquals(2021, KissKHSite.yearOf("Bloody Game (2021)"))
        assertTrue(KissKHSite.isDub("Arcane (Dub)"))
        assertFalse(KissKHSite.isDub("Arcane"))
    }

    /** Seen live 2026-11-28: "Vice-versa 2" (Inside Out 2) took the Thai series "Vice Versa". */
    @Test fun anotherNumberIsAnotherWork() {
        assertEquals(0.0, KissKHSite.titleScore("Vice-versa 2", "Vice Versa"), 0.0)
        assertEquals(0.0, KissKHSite.titleScore("Dune: Part Two", "Dune: Part One"), 0.0)
        assertEquals(1.0, KissKHSite.titleScore("Dune: Part Two", "Dune: Part Two"), 0.0)
        assertTrue(KissKHSite.titleScore("Dune : Deuxième partie", "Dune: Part Two") > 0.0)
        assertEquals(1.0, KissKHSite.titleScore("Dr. Romantic 2", "Dr. Romantic 2 - Doctor Romantic 2"), 0.0)
        assertEquals(1.0, KissKHSite.titleScore("Reply 1988", "Reply 1988"), 0.0)
        assertEquals(1.0, KissKHSite.titleScore("Arcane", "Arcane Season 2 (Dub)"), 0.0)
    }
}
