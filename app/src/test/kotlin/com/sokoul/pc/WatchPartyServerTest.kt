package com.sokoul.pc

import com.sokoul.pc.party.PartyMedia
import com.sokoul.pc.party.PartyState
import com.sokoul.pc.party.WatchParty
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.sokoul.pc.account.AccountResult
import com.sokoul.pc.account.MemoryAccountStore
import com.sokoul.pc.account.SokoulAccount
import com.sokoul.server.Database
import com.sokoul.server.PassphraseHasher
import com.sokoul.server.ServerConfig
import com.sokoul.server.Services
import com.sokoul.server.module
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** Two Sokoul clients, each signed in to its own account, against the native server started on a free port. */
class WatchPartyServerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun until(what: String, ms: Long = 8_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (check()) return
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    private fun freePort() = java.net.ServerSocket(0).use { it.localPort }

    @Test
    fun hostAndGuestStayInStep() = runBlocking {
        val port = freePort()
        val config = ServerConfig.from(java.util.Properties().apply { setProperty("port", port.toString()) })
        val services = Services(Database.open(tmp.newFolder()), hasher = PassphraseHasher(1_000), vaultKeyFile = java.io.File(tmp.newFolder(), "vault.key"))
        val engine = embeddedServer(Netty, port = port, host = "127.0.0.1") { module(config, services, webDir = null) }.start(wait = false)
        val http = OkHttpClient()
        val server = "http://127.0.0.1:$port"
        val ana = SokoulAccount(MemoryAccountStore(), http)
        val sam = SokoulAccount(MemoryAccountStore(), http)
        val host = WatchParty(http) { ana }
        val guest = WatchParty(http) { sam }
        try {
            assertTrue(ana.setServer(server) is AccountResult.Ok)
            assertTrue(ana.setupOwner("Ana", "correct horse battery", "PC") is AccountResult.Ok)
            val invite = Json.parseToJsonElement((ana.postWithSession("/api/invites", """{"email":"sam@example.test"}""") as AccountResult.Ok).value)
                .jsonObject["code"]!!.jsonPrimitive.content
            OkHttpClient().newCall(okhttp3.Request.Builder().url("$server/api/auth/join").post(
                """{"code":"$invite","name":"Sam","passphrase":"sam's long phrase"}""".toRequestBody("application/json".toMediaType()),
            ).build()).execute().close()
            assertTrue(sam.setServer(server) is AccountResult.Ok)
            assertTrue(sam.login("Sam", "sam's long phrase", "TV") is AccountResult.Ok)

            val film = PartyMedia("movie", 27205, null, null, "Inception", null)
            assertTrue(host.create("Host", film, 12.0))
            until("host in room") { host.state is PartyState.In }
            val code = (host.state as PartyState.In).code
            assertEquals(6, code.length)

            var opened: PartyMedia? = null
            guest.onMedia = { opened = it }
            assertTrue(guest.join(code, "Guest"))
            until("guest in room") { guest.state is PartyState.In }
            until("both listed") { guest.participants.size == 2 && host.participants.size == 2 }
            // The guest learns what is playing from the room itself.
            until("title reaches the guest") { opened == film }

            host.say("hello")
            until("chat reaches the guest") { guest.messages.any { it.text == "hello" && it.from == "Host" } }

            host.tell(true, 95.0, "play")
            until("playback reaches the guest") { guest.remote?.playing == true }
            assertEquals(95.0, guest.remote!!.positionSec, 0.5)
            host.tell(false, 140.0, "pause")
            until("pause reaches the guest") { guest.remote?.playing == false }
            assertEquals(140.0, guest.remote!!.positionSec, 0.5)

            val episode = PartyMedia("tv", 1399, 2, 5, "Game of Thrones", null)
            host.changeMedia(episode)
            until("next episode reaches the guest") { opened == episode }

            guest.leave()
            until("guest gone") { host.participants.size == 1 }
        } finally {
            host.leave()
            guest.leave()
            engine.stop(100, 1_000)
        }
    }
}
