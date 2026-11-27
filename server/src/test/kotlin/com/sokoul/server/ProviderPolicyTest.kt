package com.sokoul.server

import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import io.ktor.client.HttpClient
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
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger

/** Phase 3: the owner decides who may use each unverified site (openspec/changes/provider-policy). */
class ProviderPolicyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val tmdb = MockWebServer()
    private val asked = AtomicInteger()

    @Before fun start() {
        tmdb.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                MockResponse().setBody("""{"id":603,"title":"Matrix","original_title":"The Matrix","release_date":"1999-03-31"}""")
        }
        tmdb.start()
    }

    @After fun stop() = tmdb.shutdown()

    private val coflix = object : WebSource {
        override val name = "Coflix"
        override suspend fun find(query: SourceQuery): SourceResult {
            asked.incrementAndGet()
            return SourceResult.Found(listOf(SourceLink("Coflix", "File", tmdb.url("/f.mp4").toString(), AudioLanguage.VF, "1080p", LinkFormat.File, emptyMap())))
        }
    }

    private fun server() = TestServer(tmp, tmdbBaseUrl = tmdb.url("/").toString(), sources = SourceFactory { _, _ -> listOf(coflix) })

    private suspend fun HttpClient.ownerAndMember(s: TestServer): Pair<String, String> {
        val owner = setupOwner()
        val code = invite(owner).json().str("code")
        val member = postJson("/api/auth/join", """{"code":"$code","name":"Sam","passphrase":"sam's long phrase"}""").json().str("token")
        for (t in listOf(owner, member)) s.services.vault.put(getWith("/api/me", t).json().str("id"), "tmdb", "0123456789abcdef0123456789abcdef")
        return owner to member
    }

    private suspend fun HttpClient.versionCount(token: String): Int {
        val r = getWith("/api/play/versions?kind=movie&id=603", token)
        assertEquals(r.bodyAsText(), HttpStatusCode.OK, r.status)
        return r.json()["versions"]!!.jsonArray.size
    }

    private suspend fun HttpClient.setAccess(token: String, id: String, access: String) = put("/api/providers/$id") {
        contentType(ContentType.Application.Json)
        setBody("""{"access":"$access"}""")
        header(HttpHeaders.Authorization, "Bearer $token")
    }

    @Test fun `unverified sites default to the owner only and are not even asked for a member`() = testApplication {
        val s = server().also { it.install(this) }
        val (owner, member) = client.ownerAndMember(s)
        assertEquals(1, client.versionCount(owner))
        assertEquals(1, asked.get())
        assertEquals(0, client.versionCount(member))
        assertEquals(1, asked.get())
    }

    @Test fun `the owner opens a site to everyone, then closes it, and a listed version stops starting`() = testApplication {
        val s = server().also { it.install(this) }
        val (owner, member) = client.ownerAndMember(s)
        assertEquals(HttpStatusCode.NoContent, client.setAccess(owner, "coflix", "all").status)
        val listed = client.getWith("/api/play/versions?kind=movie&id=603", member).json()["versions"]!!.jsonArray
        assertEquals(1, listed.size)
        val id = listed[0].jsonObject.str("id")
        assertEquals(HttpStatusCode.NoContent, client.setAccess(owner, "coflix", "off").status)
        val start = client.postJson("/api/play/start", """{"versionId":"$id"}""", member)
        assertEquals(HttpStatusCode.Forbidden, start.status)
        assertEquals("""{"error":"source_disabled"}""", start.bodyAsText())
        assertEquals(0, client.versionCount(owner))
    }

    @Test fun `only the owner sees and changes the policy, and only for unverified sites`() = testApplication {
        val s = server().also { it.install(this) }
        val (owner, member) = client.ownerAndMember(s)
        assertEquals(HttpStatusCode.Forbidden, client.getWith("/api/providers", member).status)
        assertEquals(HttpStatusCode.Forbidden, client.setAccess(member, "coflix", "all").status)
        // A licensed service is on or off (the kill switch), never "owner only".
        assertEquals(HttpStatusCode.BadRequest, client.setAccess(owner, "tmdb", "owner").status)
        assertEquals(HttpStatusCode.BadRequest, client.setAccess(owner, "coflix", "everyone").status)
        assertEquals(HttpStatusCode.NotFound, client.setAccess(owner, "nope", "off").status)
        val list = client.getWith("/api/providers", owner).bodyAsText()
        assertTrue(list.contains(""""id":"coflix","name":"Coflix","kind":"streaming site","rights":"unverified_site""""))
        assertTrue(list.contains(""""access":"owner""""))
        assertFalse(list.contains(""""id":"tmdb","name":"TMDB","kind":"catalogue","rights":"licensed_api","sends":"titles searched, ids, language","terms":"https://www.themoviedb.org/api-terms-of-use","access":"""))
    }

    @Test fun `sports streams follow their entry`() = testApplication {
        val s = server().also { it.install(this) }
        val (_, member) = client.ownerAndMember(s)
        val r = client.getWith("/api/sports/events/1/servers", member)
        assertEquals(HttpStatusCode.Forbidden, r.status)
        assertEquals("""{"error":"source_disabled"}""", r.bodyAsText())
    }

    @Test fun `every account reads what it may use, for the apps`() = testApplication {
        val s = server().also { it.install(this) }
        val (owner, member) = client.ownerAndMember(s)
        client.setAccess(owner, "coflix", "all")
        val mine = client.getWith("/api/providers/allowed", member).bodyAsText()
        assertTrue(mine, mine.contains(""""coflix":true""") && mine.contains(""""purstream":false""") && mine.contains(""""unknownAllowed":false"""))
        val theirs = client.getWith("/api/providers/allowed", owner).bodyAsText()
        assertTrue(theirs, theirs.contains(""""purstream":true""") && theirs.contains(""""unknownAllowed":true"""))
    }

    @Test fun `ids come from display names`() {
        assertEquals("purstream", Providers.idOf("PurStream"))
        assertEquals("animesama", Providers.idOf("AnimeSama"))
        assertTrue(Providers.ALL.map { it.id }.toSet().size == Providers.ALL.size)
    }
}
