package com.sokoul.server

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Keys lent between accounts, always taken back on demand (openspec/changes/onboarding-and-key-loans). */
class KeyLoansTest {
    @get:Rule val tmp = TemporaryFolder()

    private val ownerKey = "0123456789abcdef0123456789abcdef"
    private val samKey = "fedcba9876543210fedcba9876543210"

    private class People(val owner: String, val ownerId: String, val sam: String, val samId: String, val lea: String, val leaId: String)

    private suspend fun HttpClient.people(s: TestServer): People {
        val owner = setupOwner()
        suspend fun member(name: String, email: String): String {
            val code = invite(owner, email).json().str("code")
            return postJson("/api/auth/join", """{"code":"$code","name":"$name","passphrase":"$name's long phrase"}""").json().str("token")
        }
        val sam = member("Sam", "sam@example.test")
        val lea = member("Lea", "lea@example.test")
        suspend fun id(t: String) = getWith("/api/me", t).json().str("id")
        return People(owner, id(owner), sam, id(sam), lea, id(lea))
    }

    private suspend fun HttpClient.lend(token: String, borrowerId: String, service: String = "tmdb") =
        postJson("/api/loans", """{"borrowerId":"$borrowerId","service":"$service"}""", token)

    private suspend fun HttpClient.takeBack(token: String, borrowerId: String, service: String = "tmdb") =
        delete("/api/loans/$borrowerId/$service") { header(HttpHeaders.Authorization, "Bearer $token") }

    private suspend fun HttpClient.lending(token: String, enabled: Boolean) = put("/api/settings/lending") {
        contentType(ContentType.Application.Json)
        setBody("""{"enabled":$enabled}""")
        header(HttpHeaders.Authorization, "Bearer $token")
    }

    @Test fun `nothing is lent by default and the borrower uses a lent key until it is taken back`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val p = client.people(s)
        s.services.vault.put(p.ownerId, "tmdb", ownerKey)
        assertNull(s.services.keyFor(p.samId, "tmdb"))

        assertEquals(HttpStatusCode.NoContent, client.lend(p.owner, p.samId).status)
        assertEquals(ownerKey, s.services.keyFor(p.samId, "tmdb"))
        val seen = client.getWith("/api/loans", p.sam).bodyAsText()
        assertTrue(seen.contains(""""lenderName":"Ana""""))
        // No route ever carries the value.
        assertFalse(seen.contains(ownerKey) || seen.contains(ownerKey.takeLast(4)))

        assertEquals(HttpStatusCode.NoContent, client.takeBack(p.owner, p.samId).status)
        assertNull(s.services.keyFor(p.samId, "tmdb"))
    }

    @Test fun `the borrower's own key wins, and deleting the lent key ends the loan`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val p = client.people(s)
        s.services.vault.put(p.ownerId, "tmdb", ownerKey)
        client.lend(p.owner, p.samId)
        s.services.vault.put(p.samId, "tmdb", samKey)
        assertEquals(samKey, s.services.keyFor(p.samId, "tmdb"))

        client.lend(p.owner, p.leaId)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/credentials/tmdb") { header(HttpHeaders.Authorization, "Bearer ${p.owner}") }.status)
        assertNull(s.services.keyFor(p.leaId, "tmdb"))
        assertTrue(client.getWith("/api/loans", p.owner).bodyAsText().contains(""""all":[]"""))
    }

    @Test fun `members lend only when the owner allows it, never a borrowed key, and turning it off ends their loans`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val p = client.people(s)
        s.services.vault.put(p.samId, "tmdb", samKey)
        assertEquals("""{"error":"lending_off"}""", client.lend(p.sam, p.leaId).bodyAsText())
        assertEquals(HttpStatusCode.Forbidden, client.getWith("/api/people", p.sam).status)
        assertEquals(HttpStatusCode.Forbidden, client.lending(p.sam, true).status)

        assertEquals(HttpStatusCode.NoContent, client.lending(p.owner, true).status)
        assertEquals(HttpStatusCode.NoContent, client.lend(p.sam, p.leaId).status)
        assertEquals(samKey, s.services.keyFor(p.leaId, "tmdb"))
        // Lea holds a borrowed key, not her own: she cannot pass it on.
        assertEquals("""{"error":"no_own_key"}""", client.lend(p.lea, p.ownerId).bodyAsText())
        // Someone else already lends it to Lea.
        s.services.vault.put(p.ownerId, "tmdb", ownerKey)
        assertEquals("""{"error":"already_lent"}""", client.lend(p.owner, p.leaId).bodyAsText())
        // Only the lender or the owner takes it back.
        assertEquals(HttpStatusCode.NotFound, client.takeBack(p.lea, p.leaId).status)

        assertEquals(HttpStatusCode.NoContent, client.lending(p.owner, false).status)
        assertNull(s.services.keyFor(p.leaId, "tmdb"))
        assertTrue(client.getWith("/api/loans", p.owner).bodyAsText().contains(""""all":[]"""))
    }

    @Test fun `removing a member ends every loan they gave or received`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val p = client.people(s)
        s.services.vault.put(p.ownerId, "tmdb", ownerKey)
        client.lend(p.owner, p.samId)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/members/${p.samId}") { header(HttpHeaders.Authorization, "Bearer ${p.owner}") }.status)
        assertTrue(client.getWith("/api/loans", p.owner).bodyAsText().contains(""""all":[]"""))
    }

    @Test fun `a lend is checked`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val p = client.people(s)
        assertEquals("""{"error":"no_own_key"}""", client.lend(p.owner, p.samId).bodyAsText())
        s.services.vault.put(p.ownerId, "tmdb", ownerKey)
        assertEquals("""{"error":"unknown_service"}""", client.lend(p.owner, p.samId, "nope").bodyAsText())
        // One public IP at a time on Real-Debrid: lending it would get the lender banned.
        assertEquals("""{"error":"not_lendable"}""", client.lend(p.owner, p.samId, "realdebrid").bodyAsText())
        assertEquals("""{"error":"invalid_borrower"}""", client.lend(p.owner, p.ownerId).bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.lend(p.owner, "nobody").status)
        assertTrue(client.getWith("/api/people", p.owner).bodyAsText().contains(""""name":"Lea""""))
    }
}
