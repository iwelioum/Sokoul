package com.sokoul.server

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The watch party on the native server (sokoul-server 8.4), with the events the apps used on the old one. */
class WatchPartyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val media = """{"src":"sokoul:tv:1396:1:2","title":"Breaking Bad","mediaType":"tv","mediaId":"1396","seasonNumber":1,"episodeNumber":2,"position":30}"""

    private fun ApplicationTestBuilder.sockets(): HttpClient = createClient { install(WebSockets) }

    /** The next frame of [event], skipping the others. */
    private suspend fun DefaultClientWebSocketSession.next(event: String): JsonObject = nextData(event).jsonObject

    private suspend fun DefaultClientWebSocketSession.nextData(event: String): JsonElement = withTimeout(5_000) {
        var found: JsonElement? = null
        while (found == null) {
            val frame = incoming.receive() as? Frame.Text ?: continue
            val o = Json.parseToJsonElement(frame.readText()).jsonObject
            if (o["event"]!!.jsonPrimitive.content == event) found = o["data"]!!
        }
        found!!
    }

    @Test fun `a signed-in device creates a room, another joins by code and follows the host`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val owner = client.setupOwner()
        val code = client.invite(owner).json().str("code")
        val member = client.postJson("/api/auth/join", """{"code":"$code","name":"Sam","passphrase":"sam's long phrase"}""").json().str("token")

        val created = client.postJson("/api/party/create", """{"nickname":"Ana","media":$media,"syncMode":"pro"}""", owner)
        assertEquals(HttpStatusCode.OK, created.status)
        val room = created.json()
        val joined = client.postJson("/api/party/join", """{"roomCode":"${room.str("roomCode").lowercase()}","nickname":"Sam"}""", member).json()
        assertEquals(room.str("roomId"), joined.str("roomId"))

        val ws = sockets()
        ws.webSocket("/api/party/${room.str("roomId")}/socket?nickname=Ana", { header(PARTY_TOKEN_HEADER, room.str("token")) }) {
            val host = this
            val info = next("room:info")
            assertEquals("pro", info["syncMode"]!!.jsonPrimitive.content)
            assertEquals("sokoul:tv:1396:1:2", info["media"]!!.jsonObject["src"]!!.jsonPrimitive.content)
            assertEquals(30.0, next("room:playback")["position"]!!.jsonPrimitive.double, 0.0)
            ws.webSocket("/api/party/${joined.str("roomId")}/socket?nickname=Sam", { header(PARTY_TOKEN_HEADER, joined.str("token")) }) {
                val guest = this
                val people = host.nextData("room:participants").jsonArray.map { it.jsonObject["nickname"]!!.jsonPrimitive.content }
                assertEquals(listOf("Ana", "Sam"), people)
                guest.next("room:playback")

                host.send("""{"event":"playback:update","data":{"isPlaying":true,"position":42.5,"reason":"play"}}""")
                val state = guest.next("playback:state")
                assertTrue(state["isPlaying"]!!.jsonPrimitive.boolean)
                assertEquals(42.5, state["position"]!!.jsonPrimitive.double, 0.0)
                assertEquals("play", guest.next("playback:schedule")["action"]!!.jsonPrimitive.content)

                // A guest without control is not followed.
                guest.send("""{"event":"playback:update","data":{"isPlaying":false,"position":1,"reason":"pause"}}""")
                guest.send("""{"event":"chat:message","data":{"text":"Salut"}}""")
                val chat = host.next("room:chat").let { first -> if (first["type"]!!.jsonPrimitive.content == "system") host.next("room:chat") else first }
                assertEquals("Salut", chat["text"]!!.jsonPrimitive.content)
                assertEquals("Sam", chat["senderNickname"]!!.jsonPrimitive.content)

                guest.send("""{"event":"sync:probe","data":{"probeId":"7","clientSentAt":1}}""")
                assertEquals("7", guest.next("sync:probeResult")["probeId"]!!.jsonPrimitive.content)

                host.send("""{"event":"media:change","data":{"src":"sokoul:tv:1396:1:3","title":"Breaking Bad","mediaType":"tv"}}""")
                assertEquals("sokoul:tv:1396:1:3", guest.next("media:updated")["src"]!!.jsonPrimitive.content)
            }
        }
    }

    @Test fun `a room needs a session to be made and its token to be entered`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        assertEquals(HttpStatusCode.Unauthorized, client.postJson("/api/party/create", """{"nickname":"Ana","media":$media}""").status)
        val owner = client.setupOwner()
        // Only a Sokoul title: an arbitrary address is refused.
        assertEquals(HttpStatusCode.BadRequest,
            client.postJson("/api/party/create", """{"nickname":"Ana","media":{"src":"https://example.com/film.mp4"}}""", owner).status)
        assertEquals(HttpStatusCode.NotFound, client.postJson("/api/party/join", """{"roomCode":"ZZZZZZ","nickname":"Sam"}""", owner).status)
        val room = client.postJson("/api/party/create", """{"nickname":"Ana","media":$media}""", owner).json()
        sockets().webSocket("/api/party/${room.str("roomId")}/socket", { header(PARTY_TOKEN_HEADER, "not-the-token") }) {
            assertTrue(next("error")["message"]!!.jsonPrimitive.content.startsWith("Unauthorized"))
        }
        assertEquals(1, s.services.parties.size)
    }

    @Test fun `an empty room goes after five minutes`() {
        var now = 1_000L
        val parties = WatchParties { now }
        parties.create("user", "Ana", Json.parseToJsonElement(media).jsonObject, null, null)
        assertEquals(1, parties.size)
        now += WatchParties.EMPTY_MS + 1
        assertEquals(0, parties.size)
        assertNull(WatchParties.media(Json.parseToJsonElement("""{"src":"sokoul:tv:1:1:1","poster":"http://plain.example/p.jpg"}""").jsonObject)!!["poster"])
    }
}
