package com.sokoul.pc

import com.sokoul.desktop.data.DesktopDb
import com.sokoul.desktop.data.ProviderConfig
import com.sokoul.pc.account.AccountUser
import com.sokoul.pc.account.CloudKeys
import com.sokoul.pc.account.MemoryAccountStore
import com.sokoul.pc.account.Secret
import com.sokoul.pc.account.SokoulAccount
import com.sokoul.pc.account.StoredSession
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

/** Keys follow the account across devices (openspec/changes/cloud-accounts). */
class CloudKeysTest {
    /** The account cloud's `/api/keys`, kept in memory. */
    private val cloud = mutableMapOf<String, String>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                val service = path.removePrefix("/api/keys").removePrefix("/")
                return when (request.method) {
                    "GET" -> MockResponse().setBody(
                        """{"keys":{${cloud.entries.joinToString(",") { (k, v) -> "\"$k\":{\"value\":\"$v\",\"updatedAt\":1}" }}}}""",
                    )
                    "PUT" -> {
                        cloud[service] = Json.parseToJsonElement(request.body.readUtf8()).jsonObject["value"]!!.jsonPrimitive.content
                        MockResponse().setResponseCode(204)
                    }
                    "DELETE" -> { cloud.remove(service); MockResponse().setResponseCode(204) }
                    else -> MockResponse().setResponseCode(405)
                }
            }
        }
        start()
    }
    private val dbs = mutableListOf<DesktopDb>()

    @After fun stop() {
        server.shutdown()
        dbs.forEach { it.close() }
    }

    private fun device(): Pair<DesktopDb, CloudKeys> {
        val db = DesktopDb(Files.createTempDirectory("sokoul-keys").toFile().resolve("t.db")).also { dbs += it }
        val store = MemoryAccountStore(server.url("/").toString().trimEnd('/'), StoredSession(Secret("token"), "s1", AccountUser("u1", "Sam", "member")))
        return db to CloudKeys(SokoulAccount(store, OkHttpClient()), db)
    }

    @Test fun `a key typed on the PC reaches the TV, and a change or removal follows`() = runBlocking {
        val (pc, pcKeys) = device()
        val (tv, tvKeys) = device()
        ProviderConfig.setKey(pc, "realdebrid", "RD-ONE")
        pcKeys.sync()
        assertEquals("RD-ONE", cloud["realdebrid"])
        tvKeys.sync()
        assertEquals("RD-ONE", ProviderConfig.enteredKey(tv, "realdebrid"))

        // Changed on the TV: the PC follows.
        ProviderConfig.setKey(tv, "realdebrid", "RD-TWO")
        tvKeys.sync()
        pcKeys.sync()
        assertEquals("RD-TWO", ProviderConfig.enteredKey(pc, "realdebrid"))

        // Removed on the PC: gone from the account, then from the TV.
        ProviderConfig.setKey(pc, "realdebrid", null)
        pcKeys.sync()
        assertNull(cloud["realdebrid"])
        tvKeys.sync()
        assertNull(ProviderConfig.enteredKey(tv, "realdebrid"))
    }

    @Test fun `a key the device never agreed on is sent, not overwritten`() = runBlocking {
        cloud["tmdb"] = "TMDB-CLOUD"
        val (db, keys) = device()
        ProviderConfig.setKey(db, "tmdb", "TMDB-HERE")
        keys.sync()
        assertEquals("TMDB-HERE", cloud["tmdb"])
        assertEquals("TMDB-HERE", ProviderConfig.enteredKey(db, "tmdb"))
    }

    @Test fun `only the hash of the agreed key is kept, never the value twice`() = runBlocking {
        val (db, keys) = device()
        ProviderConfig.setKey(db, "omdb", "OMDB-SECRET")
        keys.sync()
        assertEquals(CloudKeys.digest("OMDB-SECRET"), db.setting("cloud_key_seen_omdb"))
    }
}
