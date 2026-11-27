package com.sokoul.server

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.ZoneId
import java.util.Properties

/** openspec/changes/control-centre: the owner's page and its switches. */
class AdminTest {
    @get:Rule val tmp = TemporaryFolder()
    private val jwt = TestJwt()
    private val nowSeconds = System.currentTimeMillis() / 1000

    /** Access is configured, so a request with a valid assertion and Cloudflare's headers is "through the tunnel". */
    private fun server() = TestServer(tmp, config = ServerConfig.from(Properties().apply {
        setProperty("access.teamDomain", "team.cloudflareaccess.com")
        setProperty("access.audience", "aud-1")
    }))

    private fun io.ktor.server.testing.ApplicationTestBuilder.install(s: TestServer) =
        s.install(this, AccessGate(s.config, AccessKeys({ jwt.jwks })))

    private fun HttpRequestBuilder.throughTunnel() {
        header("Cf-Connecting-IP", "203.0.113.9")
        header(AccessGate.ASSERTION_HEADER, jwt.token("""{"aud":"aud-1","iss":"https://team.cloudflareaccess.com","exp":${nowSeconds + 600},"email":"owner@example.test"}"""))
    }

    private suspend fun HttpClient.ownerAndMember(): Pair<String, String> {
        val owner = setupOwner()
        val code = invite(owner, "sam@example.test").json().str("code")
        val member = postJson("/api/auth/join", """{"code":"$code","name":"Sam","passphrase":"sam's long phrase"}""").json().str("token")
        return owner to member
    }

    private suspend fun HttpClient.putJson(path: String, body: String, token: String, extra: HttpRequestBuilder.() -> Unit = {}) = put(path) {
        contentType(ContentType.Application.Json)
        setBody(body)
        header(HttpHeaders.Authorization, "Bearer $token")
        extra()
    }

    @Test fun `only the owner reaches the control centre`() = testApplication {
        val s = server().also { install(it) }
        val (owner, member) = client.ownerAndMember()
        for (r in listOf(
            client.getWith("/api/admin/overview", member),
            client.putJson("/api/admin/remote", """{"off":true}""", member),
            client.postJson("/api/admin/revoke-all", token = member),
            client.putJson("/api/admin/domain", """{"renewBy":"2027-11-26"}""", member),
        )) {
            assertEquals(HttpStatusCode.Forbidden, r.status)
            assertEquals("""{"error":"owner_only"}""", r.bodyAsText())
        }
        val overview = client.getWith("/api/admin/overview", owner).json()
        val members = overview.getValue("members").jsonObject
        assertEquals(2, members.getValue("total").jsonPrimitive.content.toInt())
        assertEquals(2, members.getValue("devices").jsonPrimitive.content.toInt())
        assertFalse(s.services.emergency.remoteOff)
    }

    @Test fun `the emergency cut closes the tunnel and can only be lifted from home`() = testApplication {
        val s = server().also { install(it) }
        val (owner, _) = client.ownerAndMember()
        assertEquals(HttpStatusCode.Unauthorized, client.getWith("/api/me", null) { throughTunnel() }.status)
        assertEquals(HttpStatusCode.NoContent, client.putJson("/api/admin/remote", """{"off":true}""", owner).status)

        for (path in listOf("/health", "/api/me", "/api/catalog/home")) {
            val r = client.getWith(path, owner) { throughTunnel() }
            assertEquals(path, HttpStatusCode.ServiceUnavailable, r.status)
            assertEquals("""{"error":"remote_off"}""", r.bodyAsText())
        }
        // Lifting it through the tunnel is refused by the cut itself.
        assertEquals(HttpStatusCode.ServiceUnavailable, client.putJson("/api/admin/remote", """{"off":false}""", owner) { throughTunnel() }.status)
        assertTrue(s.services.emergency.remoteOff)
        // At home everything works, and the switch lifts.
        assertEquals(HttpStatusCode.OK, client.getWith("/api/me", owner).status)
        assertEquals(HttpStatusCode.NoContent, client.putJson("/api/admin/remote", """{"off":false}""", owner).status)
        assertEquals(HttpStatusCode.OK, client.getWith("/health", null) { throughTunnel() }.status)
        // The switch survives a restart: it is stored on the instance.
        assertEquals(false, Emergency(s.db).remoteOff)
        s.services.admin.setRemoteOff("x", true)
        assertEquals(true, Emergency(s.db).remoteOff)
    }

    @Test fun `revoke all signs out every other device and keeps the caller`() = testApplication {
        server().also { install(it) }
        val (owner, member) = client.ownerAndMember()
        val ownerPhone = client.login(TestServer.OWNER, TestServer.OWNER_PASS, "Phone").json().str("token")
        val r = client.postJson("/api/admin/revoke-all", token = owner)
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals("""{"revoked":2}""", r.bodyAsText())
        assertEquals(HttpStatusCode.Unauthorized, client.getWith("/api/me", member).status)
        assertEquals(HttpStatusCode.Unauthorized, client.getWith("/api/me", ownerPhone).status)
        assertEquals(HttpStatusCode.OK, client.getWith("/api/me", owner).status)
    }

    @Test fun `the log keeps the owner's actions with ids and never an e-mail`() = testApplication {
        server().also { install(it) }
        val (owner, member) = client.ownerAndMember()
        val memberId = client.getWith("/api/me", member).json().str("id")
        client.invite(owner, "lea@example.test")
        client.putJson("/api/settings/lending", """{"enabled":true}""", owner)
        client.putJson("/api/providers/coflix", """{"access":"all"}""", owner)
        assertEquals(HttpStatusCode.NoContent, client.deleteWith("/api/members/$memberId", owner).status)
        val body = client.getWith("/api/admin/overview", owner).bodyAsText()
        val actions = client.getWith("/api/admin/overview", owner).json().getValue("log").jsonArray.map { it.jsonObject.str("action") }
        assertEquals(listOf("member_removed", "site_access", "lending", "invite_created", "invite_created"), actions)
        assertTrue(body.contains(""""target":"$memberId""""))
        assertTrue(body.contains(""""target":"coflix=all""""))
        assertFalse(body, body.contains("example.test"))
    }

    @Test fun `domain renewal raises an alert a month ahead, then says it expired`() = testApplication {
        val s = server().also { install(it) }
        val (owner, _) = client.ownerAndMember()
        val today = Instant.ofEpochMilli(s.now).atZone(ZoneId.systemDefault()).toLocalDate()
        assertEquals(HttpStatusCode.BadRequest, client.putJson("/api/admin/domain", """{"renewBy":"next year"}""", owner).status)
        suspend fun alerts() = client.getWith("/api/admin/overview", owner).json().getValue("alerts").jsonArray.map { it.jsonObject }
        client.putJson("/api/admin/domain", """{"renewBy":"${today.plusDays(90)}"}""", owner)
        assertTrue(alerts().none { it.str("id").startsWith("domain") })
        client.putJson("/api/admin/domain", """{"renewBy":"${today.plusDays(20)}"}""", owner)
        val soon = alerts().single { it.str("id") == "domain_soon" }
        assertEquals(20L, soon.getValue("days").jsonPrimitive.long)
        client.putJson("/api/admin/domain", """{"renewBy":"${today.minusDays(3)}"}""", owner)
        assertEquals("critical", alerts().single { it.str("id") == "domain_expired" }.str("level"))
        // No backup in the data folder yet: said once.
        assertTrue(alerts().any { it.str("id") == "no_recent_backup" })
    }

    @Test fun `domain edges, clearing the date, backup dates from their names and locked names`() = testApplication {
        val s = server().also { install(it) }
        val (owner, _) = client.ownerAndMember()
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(s.now).atZone(zone).toLocalDate()
        suspend fun overview() = client.getWith("/api/admin/overview", owner).json()
        suspend fun alertIds() = overview().getValue("alerts").jsonArray.map { it.jsonObject.str("id") }
        client.putJson("/api/admin/domain", """{"renewBy":"${today.plusDays(30)}"}""", owner)
        assertTrue(alertIds().contains("domain_soon"))
        client.putJson("/api/admin/domain", """{"renewBy":"${today.plusDays(31)}"}""", owner)
        assertFalse(alertIds().contains("domain_soon"))
        client.putJson("/api/admin/domain", """{"renewBy":"$today"}""", owner)
        assertTrue(alertIds().contains("domain_soon"))
        client.putJson("/api/admin/domain", """{"renewBy":null}""", owner)
        assertTrue(alertIds().none { it.startsWith("domain") })
        assertEquals("{}", overview().getValue("domain").toString())

        // A backup copied today of a database last written long ago: its name gives the date, not its file time.
        val backups = java.io.File(s.db.file.absoluteFile.parentFile, "backups").apply { mkdirs() }
        val name = java.time.LocalDateTime.ofInstant(Instant.ofEpochMilli(s.now), zone)
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        java.io.File(backups, "sokoul-server-$name.db").apply { writeText("x"); setLastModified(s.now - 30 * TestServer.DAY) }
        assertFalse(alertIds().contains("no_recent_backup"))

        // Five wrong passphrases for one name from one address: one locked name, not two.
        repeat(5) { client.login(TestServer.OWNER, "wrong wrong wrong wrong") }
        val locked = overview().getValue("alerts").jsonArray.map { it.jsonObject }.single { it.str("id") == "logins_locked" }
        assertEquals("1", locked.getValue("count").jsonPrimitive.content)
    }

    @Test fun `revoke all also voids a TV link confirmed but not yet picked up`() = testApplication {
        val s = server().also { install(it) }
        val (owner, _) = client.ownerAndMember()
        s.db.update(
            "INSERT INTO device_links (id, device_code_hash, user_code_hash, device_name, created_at, expires_at, confirmed_by, confirmed_at) " +
                "VALUES ('l1', X'00', X'01', 'TV', ?, ?, (SELECT id FROM users WHERE role = 'owner'), ?)",
            s.now, s.now + TestServer.HOUR, s.now,
        )
        client.postJson("/api/admin/revoke-all", token = owner)
        assertEquals(listOf(1), s.db.query("SELECT COUNT(*) FROM device_links WHERE consumed_at IS NOT NULL") { it.getInt(1) })
    }
}

private suspend fun HttpClient.getWith(path: String, token: String?, extra: HttpRequestBuilder.() -> Unit): io.ktor.client.statement.HttpResponse =
    get(path) {
        token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        extra()
    }

private suspend fun HttpClient.deleteWith(path: String, token: String): io.ktor.client.statement.HttpResponse =
    delete(path) { header(HttpHeaders.Authorization, "Bearer $token") }
