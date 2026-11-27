package com.sokoul.pc

import com.sokoul.pc.update.AppUpdater
import com.sokoul.pc.update.SignedManifest
import com.sokoul.pc.update.UpdateManifest
import com.sokoul.pc.update.UpdateSigning
import com.sokoul.pc.update.UpdateSource
import com.sokoul.pc.update.UpdateState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** openspec/changes/updates-and-recovery D4: the device offers and keeps only what the owner's key signed. */
class UpdaterTest {
    @get:Rule val tmp = TemporaryFolder()
    private val pair = UpdateSigning.newKeyPair()
    private val public = UpdateSigning.publicKeyText(pair.public)
    private val apk = ByteArray(5000) { (it % 251).toByte() }

    private fun manifest(code: Int, bytes: ByteArray = apk) =
        UpdateManifest("tv", "1.${code % 100}.0", code, "sokoul-tv.apk", bytes.size.toLong(), UpdateSigning.sha256Hex(bytes))

    private inner class Fake(var signed: SignedManifest?, var file: ByteArray = apk, var signedIn: Boolean = true, var fails: Boolean = false) : UpdateSource {
        override fun signedIn() = signedIn
        override suspend fun manifest(app: String): SignedManifest? = if (fails) throw java.io.IOException("down") else signed
        override suspend fun download(app: String, target: File) { target.writeBytes(file) }
    }

    private fun updater(source: UpdateSource, key: String? = public, installed: Int = 10100) =
        AppUpdater(source, key, installed, tmp.newFolder())

    @Test fun `a newer signed version is offered, an older or equal one is not`() = runBlocking {
        val newer = UpdateSigning.sign(manifest(10200), pair.private)
        assertTrue(updater(Fake(newer)).check() is UpdateState.Available)
        assertEquals(UpdateState.UpToDate, updater(Fake(UpdateSigning.sign(manifest(10100), pair.private))).check())
        assertEquals(UpdateState.UpToDate, updater(Fake(null)).check())
    }

    @Test fun `nothing is offered without the key, a session, or a valid signature`() = runBlocking {
        val newer = UpdateSigning.sign(manifest(10200), pair.private)
        assertEquals(UpdateState.Off, updater(Fake(newer), key = null).check())
        assertEquals(UpdateState.NotSignedIn, updater(Fake(newer, signedIn = false)).check())
        val forged = SignedManifest(newer.manifest.replace("10200", "10300"), newer.signature)
        assertTrue(updater(Fake(forged)).check() is UpdateState.Failed)
        val otherKey = UpdateSigning.sign(manifest(10200), UpdateSigning.newKeyPair().private)
        assertTrue(updater(Fake(otherKey)).check() is UpdateState.Failed)
        assertTrue(updater(Fake(newer, fails = true)).check() is UpdateState.Failed)
    }

    @Test fun `a file that does not match the signed hash is deleted`() = runBlocking {
        val m = manifest(10200)
        var reason: Any? = null
        val good = updater(Fake(null)).fetch(m) { reason = it }
        assertNotNull(good)
        assertTrue(good!!.readBytes().contentEquals(apk))

        val changed = apk.copyOf().also { it[10] = 99 }
        val bad = updater(Fake(null, file = changed)).fetch(m) { reason = it }
        assertNull(bad)
        assertNotNull(reason)
    }
}
