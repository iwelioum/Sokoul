package com.sokoul.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.Properties

/** Phase 1 of the private-infrastructure plan (openspec/changes/harden-private-server). */
class HardeningTest {
    @get:Rule val tmp = TemporaryFolder()

    // S1 — a URL a member typed must not reach the owner's PC or home network.

    @Test fun `public-only client refuses an IP literal on loopback without sending anything`() {
        MockWebServer().use { upstream ->
            upstream.enqueue(MockResponse().setBody("#EXTM3U"))
            upstream.start()
            val client = OkHttpClient.Builder().onlyPublicInternet().build()
            try {
                client.newCall(Request.Builder().url("http://127.0.0.1:${upstream.port}/get.php").build()).execute().close()
                fail("a loopback address must be refused")
            } catch (_: IOException) {
                // Refused.
            }
            assertEquals(0, upstream.requestCount)
        }
    }

    @Test fun `public-only client refuses a name that resolves to loopback`() {
        MockWebServer().use { upstream ->
            upstream.start()
            val client = OkHttpClient.Builder().onlyPublicInternet().build()
            try {
                client.newCall(Request.Builder().url("http://localhost:${upstream.port}/").build()).execute().close()
                fail("localhost must be refused")
            } catch (_: IOException) {
                // Refused.
            }
            assertEquals(0, upstream.requestCount)
        }
    }

    @Test fun `the guard survives newBuilder, as each service derives its own client`() {
        MockWebServer().use { upstream ->
            upstream.start()
            val derived = OkHttpClient.Builder().onlyPublicInternet().build().newBuilder().dns(okhttp3.Dns.SYSTEM).build()
            try {
                derived.newCall(Request.Builder().url("http://127.0.0.1:${upstream.port}/").build()).execute().close()
                fail("a client derived from the public-only one must keep refusing private addresses")
            } catch (_: IOException) {
                // Refused at the socket even with the DNS filter replaced.
            }
            assertEquals(0, upstream.requestCount)
        }
    }

    // S2 — the call log never holds a stream capability.

    @Test fun `stream paths are masked in the call log`() {
        assertEquals("/api/stream/***", loggedPath("/api/stream/0123456789abcdef/index.m3u8"))
        assertEquals("/api/stream/***", loggedPath("/api/stream/abc/c/sealed-upstream-address"))
        assertEquals("/api/catalog/home", loggedPath("/api/catalog/home"))
    }

    // S10 — no video through the Cloudflare tunnel unless the owner turns it on.

    @Test fun `video paths are recognised`() {
        for (path in listOf(
            "/api/stream/x/index.m3u8", "/api/stream/x/media", "/api/play/start", "/api/live/start",
            "/api/live/replay/start", "/api/live/vod/movie/start", "/api/sports/events/42/start",
        )) assertTrue(path, isVideoPath(path))
        for (path in listOf("/api/play/versions", "/api/live/channels", "/api/catalog/home", "/api/sports/events"))
            assertFalse(path, isVideoPath(path))
    }

    private val jwt = TestJwt()
    private val now = System.currentTimeMillis() / 1000

    private fun accessConfig(remoteVideo: Boolean, lanUrl: String? = null) = ServerConfig.from(Properties().apply {
        setProperty("access.teamDomain", "team.cloudflareaccess.com")
        setProperty("access.audience", "aud-1")
        if (remoteVideo) setProperty("remote.video", "true")
        if (lanUrl != null) { setProperty("lan", "true"); setProperty("bind", "0.0.0.0"); setProperty("lan.url", lanUrl) }
    })

    private fun ApplicationTestBuilder.app(config: ServerConfig) {
        val services = Services(Database.open(tmp.newFolder()), hasher = PassphraseHasher(1_000), vaultKeyFile = java.io.File(tmp.newFolder(), "vault.key"))
        application { module(config, services, AccessGate(config, AccessKeys({ jwt.jwks }))) }
    }

    private fun io.ktor.client.request.HttpRequestBuilder.throughTunnel() {
        header("Cf-Connecting-IP", "203.0.113.9")
        header(AccessGate.ASSERTION_HEADER, jwt.token("""{"aud":"aud-1","iss":"https://team.cloudflareaccess.com","exp":${now + 600}}"""))
    }

    @Test fun `remote video is refused through the tunnel by default`() = testApplication {
        app(accessConfig(remoteVideo = false))
        val stream = client.get("/api/stream/some-id/index.m3u8") { throughTunnel() }
        assertEquals(HttpStatusCode.Forbidden, stream.status)
        assertTrue(stream.bodyAsText().contains(""""error":"remote_video_off""""))
        val start = client.post("/api/play/start") { throughTunnel() }
        assertEquals(HttpStatusCode.Forbidden, start.status)
        assertTrue(start.bodyAsText().contains(""""error":"remote_video_off""""))
        // Browsing still works through the tunnel (reaches the session lock).
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/catalog/home") { throughTunnel() }.status)
    }

    @Test fun `video at home is untouched`() = testApplication {
        app(accessConfig(remoteVideo = false))
        // No Cloudflare header: the PC itself. The relay answers (unknown stream), the video lock does not.
        val r = client.get("/api/stream/some-id/index.m3u8")
        assertFalse(r.bodyAsText().contains("remote_video_off"))
    }

    @Test fun `the owner can turn remote video on`() = testApplication {
        app(accessConfig(remoteVideo = true))
        val r = client.get("/api/stream/some-id/index.m3u8") { throughTunnel() }
        assertFalse(r.bodyAsText().contains("remote_video_off"))
    }

    @Test fun `the refusal names the home address when the server listens at home`() = testApplication {
        app(accessConfig(remoteVideo = false, lanUrl = "http://192.168.0.20:25570/"))
        val body = client.get("/api/stream/some-id/index.m3u8") { throughTunnel() }.bodyAsText()
        assertTrue(body, body.contains(""""homeUrl":"http://192.168.0.20:25570""""))
    }

    @Test fun `declared subnets are the only home network`() {
        val home = Cidr.parseList("192.168.0.0/24, 100.64.0.0/10")
        assertTrue(AccessGate.isAllowedLocal("192.168.0.42", lan = true, subnets = home))
        assertTrue(AccessGate.isAllowedLocal("100.101.1.2", lan = true, subnets = home))
        assertFalse(AccessGate.isAllowedLocal("192.168.1.42", lan = true, subnets = home))
        assertFalse(AccessGate.isAllowedLocal("10.0.0.5", lan = true, subnets = home))
        assertTrue(AccessGate.isAllowedLocal("127.0.0.1", lan = true, subnets = home))
        assertFalse(AccessGate.isAllowedLocal("192.168.0.42", lan = false, subnets = home))
        assertTrue(Cidr.parse("fd00::/8")!!.contains(java.net.InetAddress.getByName("fd12::1")))
        assertEquals(null, Cidr.parse("example.com/24"))
        assertEquals(null, Cidr.parse("192.168.0.0/33"))
    }
}
