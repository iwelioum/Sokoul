package com.sokoul.pc

import com.sokoul.iptv.data.debrid.RealDebridApi
import com.sokoul.pc.playback.sources.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

/** The host-link tool unlocks with the user's own Real-Debrid key, asked by the app itself. */
class DebridToolsTest {
    private fun service(server: MockWebServer, key: String? = "fixture-key") = DebridToolsService(
        RealDebridApi(OkHttpClient(), { key }, base = server.url("/rest/1.0").toString(), spacingMs = 0),
        hasKey = { key != null },
    )

    @Test fun aHostLinkIsUnlockedWithTheUsersKeyAndKeepsItsFileIdentity() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"download":"https://media.example/file.mp4?signature=fixture","filename":"Episode.mp4","filesize":1000000,"mimeType":"video/mp4"}"""))
            val tool = service(server)
            assertEquals(listOf(HostDebridProvider.REALDEBRID), tool.providers())
            val result = tool.unlock("https://host.example/file/1")
            assertTrue(result.playable)
            assertEquals("Episode.mp4", result.filename)
            assertEquals(1000000L, result.filesize)
            assertEquals("media.example", result.host)
            val unlock = server.takeRequest()
            assertEquals("/rest/1.0/unrestrict/link", unlock.path)
            assertEquals("Bearer fixture-key", unlock.getHeader("Authorization"))
            assertTrue(unlock.body.readUtf8().contains("host.example"))
        }
    }

    @Test fun withoutAKeyOrWithAPrivateLinkNothingIsAsked() = runBlocking {
        MockWebServer().use { server ->
            try { service(server, key = null).providers(); fail("No key must be explicit") }
            catch (failure: DebridToolException) { assertEquals(DebridToolFailure.Configuration, failure.reason) }
            try { service(server).unlock("http://127.0.0.1/file"); fail("A local link must fail") }
            catch (failure: DebridToolException) { assertEquals(DebridToolFailure.InvalidLink, failure.reason) }
            assertEquals(0, server.requestCount)
            assertFalse(DebridToolsService.publicLink("http://[::1]/file"))
            assertFalse(DebridToolsService.publicLink("https://user:secret@host.example/file"))
            assertFalse(DebridToolsService.publicLink("file:///private"))
        }
    }

    @Test fun aRefusalIsNotAnOutage() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"hoster_unavailable","error_code":19}"""))
            val tool = service(server)
            val outage = runCatching { tool.unlock("https://host.example/1") }.exceptionOrNull() as DebridToolException
            assertEquals(DebridToolFailure.Unavailable, outage.reason)
        }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"hoster_unsupported","error_code":16}"""))
            val refused = runCatching { service(server).unlock("https://host.example/1") }.exceptionOrNull() as DebridToolException
            assertEquals(DebridToolFailure.ProviderRefused, refused.reason)
        }
        assertFalse(DebridToolResult("https://media.example/archive.zip", "archive.zip", 0, "host", HostDebridProvider.REALDEBRID).playable)
    }
}
