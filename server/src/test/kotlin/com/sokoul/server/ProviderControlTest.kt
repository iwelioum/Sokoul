package com.sokoul.server

import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Phase 6, control centre: each provider's state, its use over a day and the owner's kill switch. */
class ProviderControlTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `hosts map to the licensed services only`() {
        assertEquals("tmdb", Providers.idOfHost("api.themoviedb.org"))
        assertEquals("tmdb", Providers.idOfHost("127.0.0.1", tmdbHost = "127.0.0.1"))
        assertEquals("realdebrid", Providers.idOfHost("api.real-debrid.com"))
        assertEquals("opensubtitles", Providers.idOfHost("api.opensubtitles.com"))
        assertEquals("anilist", Providers.idOfHost("graphql.anilist.co"))
        assertEquals("mangadex", Providers.idOfHost("uploads.mangadex.org"))
        assertNull(Providers.idOfHost("notreal-debrid.com"))
        assertNull(Providers.idOfHost("coflix.example"))
    }

    @Test fun `use is counted by the hour and forgotten after a day`() {
        var now = 1_000_000_000_000L
        val usage = ProviderUsage { now }
        usage.record("tmdb", true)
        usage.record("tmdb", false)
        now += 23 * 3_600_000L
        usage.record("tmdb", true)
        assertEquals(3 to 1, usage.lastDay("tmdb"))
        now += 2 * 3_600_000L
        assertEquals(1 to 0, usage.lastDay("tmdb"))
        assertEquals(0 to 0, usage.lastDay("anilist"))
    }

    @Test fun `the gate counts failures and refuses a service switched off`() {
        val db = Database.open(tmp.newFolder())
        val policy = ProviderPolicy(db) { 0L }
        val usage = ProviderUsage { 0L }
        MockWebServer().use { upstream ->
            upstream.enqueue(MockResponse().setResponseCode(200))
            upstream.enqueue(MockResponse().setResponseCode(401))
            upstream.enqueue(MockResponse().setResponseCode(503))
            val client = OkHttpClient.Builder().addInterceptor(ProviderGate({ "tmdb" }, policy::isOn, usage)).build()
            repeat(3) { client.newCall(Request.Builder().url(upstream.url("/")).build()).execute().close() }
            // A refused key is the user's business: only the 503 counts as the service failing.
            assertEquals(3 to 1, usage.lastDay("tmdb"))

            policy.set("tmdb", ProviderAccess.OFF)
            try {
                client.newCall(Request.Builder().url(upstream.url("/")).build()).execute().close()
                fail("a switched-off service must not be called")
            } catch (e: ProviderOffException) {
                assertEquals("tmdb", e.provider)
            }
            assertEquals(3, upstream.requestCount)
            // Read back from the database by a new policy, as after a restart.
            assertFalse(ProviderPolicy(db) { 0L }.isOn("tmdb"))
        }
    }

    @Test fun `the owner switches a licensed service off and on, and the page shows it`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val owner = client.setupOwner()
        suspend fun access(id: String, value: String) = client.put("/api/providers/$id") {
            contentType(ContentType.Application.Json)
            setBody("""{"access":"$value"}""")
            header(HttpHeaders.Authorization, "Bearer $owner")
        }
        // A licensed service is on or off, never "owner only".
        assertEquals(HttpStatusCode.BadRequest, access("tmdb", "owner").status)
        assertEquals(HttpStatusCode.NoContent, access("tmdb", "off").status)
        assertFalse(s.services.providers.isOn("tmdb"))
        assertNull(s.services.keyFor("any-user", "tmdb"))

        val overview = client.getWith("/api/admin/overview", owner).json()
        val list = overview.getValue("providers").jsonArray.map { it.jsonObject }
        val tmdb = list.single { it.getValue("id").jsonPrimitive.content == "tmdb" }
        assertEquals("off", tmdb.getValue("access").jsonPrimitive.content)
        assertEquals("0", tmdb.getValue("calls").jsonPrimitive.content)
        // IPTV goes to each user's own provider: the server does not count it.
        val iptv = list.single { it.getValue("id").jsonPrimitive.content == "iptv" }
        assertEquals("null", iptv["calls"].toString())
        assertEquals("owner", list.single { it.getValue("id").jsonPrimitive.content == "coflix" }.getValue("access").jsonPrimitive.content)
        val log = overview.getValue("log").jsonArray.map { it.jsonObject }
        assertTrue(log.any { it.getValue("action").jsonPrimitive.content == "provider_switch" && it.getValue("target").jsonPrimitive.content == "tmdb=off" })

        assertEquals(HttpStatusCode.NoContent, access("tmdb", "all").status)
        assertTrue(s.services.providers.isOn("tmdb"))
    }
}
