package com.sokoul.sources.omega

import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class OmegaTest {
    private fun withServer(block: suspend (MockWebServer, String) -> Unit) = runTest {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        try {
            block(server, "http://127.0.0.1:${server.port}")
        } finally {
            server.shutdown()
        }
    }

    @Test fun resolvesMovieLinksByImdbIdentity() = withServer { server, site ->
        server.enqueue(MockResponse().setBody(
            """<div class="_player"></div><ul class="_source_list"><li data-link="https://uqload.cx/embed-a">Lecteur A</li><li data-link="/local">Self</li><li data-link="http://plain.example/x">Plain</li></ul>""",
        ))
        val result = Omega(OkHttpClient(), { _, _ -> "tt0012345" }, site).find(SourceQuery("movie", 42)) as SourceResult.Found
        assertEquals("https://uqload.cx/embed-a", result.links.single().url)
        assertEquals("/film/0012345", server.takeRequest().path)
    }

    @Test fun resolvesOnlyTheRequestedEpisodeAndSeason() = withServer { server, site ->
        server.enqueue(MockResponse().setBody(
            """<div class="_root"><div class="_stab" data-season="x">Saison 1</div><div class="_grp" data-season="x"><div class="_ep" data-label="S1 E2 VF" data-link="https://uqload.cx/embed-2"><span class="_epn">2</span></div><div class="_ep" data-label="S1 E3 VOSTFR" data-link="https://uqload.cx/embed-3"><span class="_epn">3</span></div></div></div>""",
        ))
        val result = Omega(OkHttpClient(), { _, _ -> "tt0012345" }, site)
            .find(SourceQuery("tv", 42, season = 1, episode = 3)) as SourceResult.Found
        assertEquals("https://uqload.cx/embed-3", result.links.single().url)
        assertEquals("VOSTFR", result.links.single().language?.name)
        assertTrue(server.takeRequest().path!!.endsWith("/serial/0012345"))
    }

    @Test fun withoutASiteItIsNotFoundWithoutAsking() = runTest {
        var asked = false
        val result = Omega(OkHttpClient(), { _, _ -> asked = true; "tt0012345" }).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.NotFound, result)
        assertEquals(false, asked)
    }

    @Test fun aPlainHttpSiteIsRefused() = runTest {
        val result = Omega(OkHttpClient(), { _, _ -> "tt0012345" }, "http://frenchcloud.example").find(SourceQuery("movie", 42))
        assertEquals(SourceResult.NotFound, result)
    }

    @Test fun aPageThatIsNotTheCatalogueMeansTheSiteChanged() = withServer { server, site ->
        server.enqueue(MockResponse().setBody("<html><body>Domain registration has expired.</body></html>"))
        val result = Omega(OkHttpClient(), { _, _ -> "tt0012345" }, site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.Unavailable(SourceResult.HOST_CHANGED), result)
    }

    @Test fun aMissingFilmIsNotFound() = withServer { server, site ->
        server.enqueue(MockResponse().setResponseCode(404))
        val result = Omega(OkHttpClient(), { _, _ -> "tt0012345" }, site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.NotFound, result)
    }

    @Test fun anUnknownImdbIdentityIsNotFoundWithoutAsking() = withServer { server, site ->
        val result = Omega(OkHttpClient(), { _, _ -> "nm123" }, site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.NotFound, result)
        assertEquals(0, server.requestCount)
    }

    @Test fun aRefusedPageIsBlocked() = withServer { server, site ->
        server.enqueue(MockResponse().setResponseCode(403))
        val result = Omega(OkHttpClient(), { _, _ -> "tt0012345" }, site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
    }
}
