package com.sokoul.sources.swiftflow

import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwiftFlowTest {
    private fun source(server: MockWebServer, now: () -> Long = { 0L }) =
        SwiftFlow(OkHttpClient(), server.url("/").toString().trimEnd('/'), "fixture-key", now)

    private fun withServer(vararg answers: MockResponse, block: suspend (MockWebServer) -> Unit) = runTest {
        val server = MockWebServer()
        answers.forEach(server::enqueue)
        server.start()
        try { block(server) } finally { server.shutdown() }
    }

    @Test fun resolvesTheFilmPlayerFromItsJsonCatalog() = withServer(MockResponse().setBody(
        """{"success":true,"data":{"title":"Film","sources":[{"quality":"1080p","language":"VF"}]}}""",
    )) { server ->
        val result = source(server).find(SourceQuery("movie", 42)) as SourceResult.Found
        assertEquals(1, result.links.size)
        assertTrue(result.links.single().url.contains("movies%2F42%2Fplayer"))
        assertTrue(result.links.single().url.contains("api_key=fixture-key"))
        assertEquals("1080p", result.links.single().name)
        assertTrue(server.takeRequest().path!!.contains("route=movies%2F42"))
    }

    @Test fun oneFilmPlayerCarriesEveryVersionsAudio() = withServer(MockResponse().setBody(
        """{"success":true,"data":{"sources":[{"quality":"1080p","language":"VF"},{"quality":"720p","language":"VOSTFR"},{"quality":"Unknown","language":"VO"}]}}""",
    )) { server ->
        val link = (source(server).find(SourceQuery("movie", 42)) as SourceResult.Found).links.single()
        assertEquals(AudioLanguage.MULTI, link.language)
    }

    @Test fun aFilmWithOnlySubtitledSourcesIsVostfr() = withServer(MockResponse().setBody(
        """{"success":true,"data":{"sources":[{"quality":"Unknown","language":"VOSTFR"}]}}""",
    )) { server ->
        val link = (source(server).find(SourceQuery("movie", 42)) as SourceResult.Found).links.single()
        assertEquals(AudioLanguage.VOSTFR, link.language)
        assertEquals("SwiftFlow", link.name)
    }

    @Test fun selectsTheRequestedSeasonAndEpisode() = withServer(MockResponse().setBody(
        """{"success":true,"data":{"seasons":[{"season":"S01","episodes":[{"episode_number":2,"language":"VOSTFR"},{"episode_number":3,"language":"VF"}]}]}}""",
    )) { server ->
        val result = source(server).find(SourceQuery("tv", 42, season = 1, episode = 3)) as SourceResult.Found
        assertTrue(result.links.single().url.contains("series%2F42%2Fplayer"))
        assertTrue(result.links.single().url.contains("episode=3"))
        assertEquals("VF", result.links.single().language?.name)
    }

    @Test fun aSeriesIsAskedOnceAnHourForAllItsEpisodes() = withServer(MockResponse().setBody(
        """{"success":true,"data":{"seasons":[{"season":"S01","episodes":[{"episode_number":1,"language":"VF"},{"episode_number":2,"language":"VF"}]}]}}""",
    )) { server ->
        var clock = 0L
        val source = source(server) { clock }
        assertTrue(source.find(SourceQuery("tv", 42, 1, 1)) is SourceResult.Found)
        assertTrue(source.find(SourceQuery("tv", 42, 1, 2)) is SourceResult.Found)
        assertEquals(SourceResult.NotFound, source.find(SourceQuery("tv", 42, 2, 1)))
        assertEquals(1, server.requestCount)
        clock = 61 * 60_000L
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"success":false}"""))
        assertEquals(SourceResult.NotFound, source.find(SourceQuery("tv", 42, 1, 1)))
        assertEquals(2, server.requestCount)
    }

    @Test fun aTitleSwiftFlowDoesNotHaveIsNotFound() = withServer(
        MockResponse().setResponseCode(404).setBody("""{"success":false}"""),
    ) { server ->
        assertEquals(SourceResult.NotFound, source(server).find(SourceQuery("movie", 42)))
    }

    @Test fun oddJsonIsNoCrash() = withServer(
        MockResponse().setBody("""{"success":true,"data":{"sources":{"oops":1}}}"""),
        MockResponse().setBody("""{"success":true,"data":{"seasons":null}}"""),
    ) { server ->
        assertEquals(SourceResult.NotFound, source(server).find(SourceQuery("movie", 42)))
        assertEquals(SourceResult.NotFound, source(server).find(SourceQuery("tv", 42, 1, 1)))
    }

    @Test fun aRefusalIsBlockedAndAPageIsAFailure() = withServer(
        MockResponse().setResponseCode(429),
        MockResponse().setBody("<html>maintenance</html>"),
    ) { server ->
        assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), source(server).find(SourceQuery("movie", 42)))
        assertEquals(SourceResult.Unavailable(SourceResult.NETWORK), source(server).find(SourceQuery("movie", 43)))
    }

    @Test fun aRedirectIsNotFollowedAndMeansTheApiMoved() = withServer(
        MockResponse().setResponseCode(301).setHeader("Location", "https://elsewhere.example/"),
    ) { server ->
        assertEquals(SourceResult.Unavailable(SourceResult.HOST_CHANGED), source(server).find(SourceQuery("movie", 42)))
        assertEquals(1, server.requestCount)
    }

    @Test fun missingPartnerConfigurationIsNotFoundWithoutARequest() = runTest {
        assertEquals(SourceResult.NotFound, SwiftFlow(OkHttpClient(), null, null).find(SourceQuery("movie", 42)))
        assertEquals(SourceResult.NotFound, SwiftFlow(OkHttpClient(), "https://swiftflow.example", " ").find(SourceQuery("movie", 42)))
        assertEquals(SourceResult.NotFound, SwiftFlow(OkHttpClient(), "", "fixture-key").find(SourceQuery("movie", 42)))
    }

    @Test fun aPlainHttpBaseIsRefusedSoTheKeyNeverTravelsInClear() = runTest {
        assertEquals(SourceResult.NotFound, SwiftFlow(OkHttpClient(), "http://swiftflow.example", "fixture-key").find(SourceQuery("movie", 42)))
    }
}
