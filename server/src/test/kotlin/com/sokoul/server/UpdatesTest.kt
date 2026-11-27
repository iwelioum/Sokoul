package com.sokoul.server

import com.sokoul.pc.update.SignedManifest
import com.sokoul.pc.update.UpdateSigning
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** openspec/changes/updates-and-recovery D3–D4: signed manifests, their routes, and the versions in use. */
class UpdatesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `version codes come from the version`() {
        assertEquals(10203, UpdateSigning.versionCode("1.2.3"))
        assertEquals(10000, UpdateSigning.versionCode("1"))
        assertEquals(990000, UpdateSigning.versionCode("99.0"))
    }

    @Test fun `a signed manifest verifies, a changed one or another key does not`() {
        val pair = UpdateSigning.newKeyPair()
        val public = UpdateSigning.publicKeyText(pair.public)
        val apk = tmp.newFile("app.apk").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        val updates = Updates(tmp.newFolder())
        val published = updates.publish("tv", apk, "1.2.0", 10200, "Notes", UpdateSigning.loadPrivateKey(pair.private.encoded))
        // Required by default: devices below 1.2.0 must install it; --optional leaves it a choice.
        assertEquals(10200, published.manifest.minVersionCode)
        assertEquals(0, updates.publish("tv", apk, "1.2.0", 10200, null, UpdateSigning.loadPrivateKey(pair.private.encoded), required = false).manifest.minVersionCode)
        val signed = updates.current("tv")!!

        val manifest = UpdateSigning.verify(signed, public)!!
        assertEquals(10200, manifest.versionCode)
        assertEquals(UpdateSigning.sha256Hex(apk.readBytes()), manifest.sha256)
        assertEquals(published.file, updates.file("tv")!!.name)

        assertNull(UpdateSigning.verify(SignedManifest(signed.manifest.replace("10200", "10300"), signed.signature), public))
        assertNull(UpdateSigning.verify(signed, UpdateSigning.publicKeyText(UpdateSigning.newKeyPair().public)))
        assertNull(UpdateSigning.verify(SignedManifest(signed.manifest, "not base64!"), public))
        assertNull(updates.current("windows"))
    }

    @Test fun `a new version replaces the old file`() {
        val key = UpdateSigning.newKeyPair().private
        val root = tmp.newFolder()
        val updates = Updates(root)
        updates.publish("tv", tmp.newFile("a.apk").apply { writeText("one") }, "1.0.0", 10000, null, key)
        updates.publish("tv", tmp.newFile("b.apk").apply { writeText("two") }, "1.1.0", 10100, null, key)
        // A version the devices could not fetch, or a code that does not match it, is refused before anything moves.
        for ((version, code) in listOf("1.2.0-beta" to 10200, "../1.2.0" to 10200, "1.2.0" to 10300)) {
            assertTrue(runCatching { updates.publish("tv", tmp.newFile().apply { writeText("x") }, version, code, null, key) }.isFailure)
        }
        assertEquals(listOf("sokoul-tv-1.1.0.apk"), File(root, "tv").listFiles { f -> f.name.endsWith(".apk") }!!.map { it.name })
    }

    @Test fun `signed-in devices read the manifest and the file, and the overview lists the versions`() = testApplication {
        val s = TestServer(tmp).also { it.install(this) }
        val owner = client.setupOwner()
        assertEquals(HttpStatusCode.NotFound, client.getWith("/api/updates/tv", owner).status)
        val key = UpdateSigning.newKeyPair()
        val bytes = ByteArray(10_000) { (it * 7).toByte() }
        s.services.updates.publish("tv", tmp.newFile("x.apk").apply { writeBytes(bytes) }, "1.1.0", 10100, null, key.private)

        assertEquals(HttpStatusCode.Unauthorized, client.getWith("/api/updates/tv", null).status)
        val body = client.getWith("/api/updates/tv", owner).json()
        val signed = SignedManifest(body.str("manifest"), body.str("signature"))
        assertNotNull(UpdateSigning.verify(signed, UpdateSigning.publicKeyText(key.public)))
        val file = client.getWith("/api/updates/tv/file", owner)
        assertEquals(HttpStatusCode.OK, file.status)
        assertArrayEquals(bytes, file.readRawBytes())

        // Two devices announce their versions; an odd header is ignored.
        client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $owner"); header(CLIENT_HEADER, "tv/1.1.0 (10100)") }
        val second = client.postJson("/api/auth/login", """{"name":"${TestServer.OWNER}","passphrase":"${TestServer.OWNER_PASS}","deviceName":"Tablet"}""").json().str("token")
        client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $second"); header(CLIENT_HEADER, "tv/1.0.0 (10000)") }
        client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $second"); header(CLIENT_HEADER, "<script>") }
        val clients = client.getWith("/api/admin/overview", owner).json().getValue("clients").jsonArray.map { it.jsonObject }
        val versions = clients.associate { it.str("client") to it.str("devices").toInt() }
        assertEquals(1, versions["tv/1.1.0 (10100)"])
        assertEquals(1, versions["tv/1.0.0 (10000)"])
        assertTrue(versions.keys.none { it.contains("<") })
    }
}
