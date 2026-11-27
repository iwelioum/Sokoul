package com.sokoul.pc

import com.sokoul.pc.update.AppUpdater
import com.sokoul.pc.update.SignedManifest
import com.sokoul.pc.update.UpdateManifest
import com.sokoul.pc.update.UpdateSigning
import com.sokoul.pc.update.UpdateSource
import com.sokoul.pc.update.UpdateState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun manifest(code: Int, bytes: ByteArray = apk, min: Int = 0) =
        UpdateManifest("tv", "1.${code % 100}.0", code, "sokoul-tv.apk", bytes.size.toLong(), UpdateSigning.sha256Hex(bytes), minVersionCode = min)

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

    @Test fun `a version is required only when the signed minimum is above this one`() = runBlocking {
        val required = updater(Fake(UpdateSigning.sign(manifest(10200, min = 10200), pair.private))).check()
        assertTrue((required as UpdateState.Available).required)
        val optional = updater(Fake(UpdateSigning.sign(manifest(10200, min = 0), pair.private))).check()
        assertFalse((optional as UpdateState.Available).required)
        // Raising the minimum in the text breaks the signature: nobody but the owner can force a version.
        val signed = UpdateSigning.sign(manifest(10200, min = 0), pair.private)
        val forged = SignedManifest(signed.manifest.trimEnd().removeSuffix("}") + ",\"minVersionCode\":10200}", signed.signature)
        assertTrue(updater(Fake(forged)).check() !is UpdateState.Available)
    }

    @Test fun `a server without updates is told apart from one that does not answer`() = runBlocking {
        val none = object : UpdateSource {
            override fun signedIn() = true
            override suspend fun manifest(app: String): SignedManifest? = throw com.sokoul.pc.update.NoUpdatesHere()
            override suspend fun download(app: String, target: File) = Unit
        }
        val state = updater(none).check() as UpdateState.Failed
        assertTrue(state.message.text().contains("updates", ignoreCase = true) || state.message.text().contains("mises à jour"))
    }

    @Test fun `a required version downloads and installs at once, but waits for the end of a video`() = runBlocking {
        var watching = true
        val installed = mutableListOf<File>()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val controller = com.sokoul.pc.update.UpdateController(
            updater(Fake(UpdateSigning.sign(manifest(10200, min = 10200), pair.private))), scope,
            install = { installed += it; com.sokoul.pc.update.InstallOutcome.Started }, busy = { watching }, busyPollMs = 50,
        )
        controller.check()
        kotlinx.coroutines.withTimeout(5_000) { while (controller.state !is UpdateState.Downloading && installed.isEmpty() && controller.required == null) kotlinx.coroutines.delay(20) }
        kotlinx.coroutines.delay(300)
        assertNotNull(controller.required)
        assertFalse(controller.blocking) // not over the video
        assertTrue(installed.isEmpty())
        watching = false
        assertTrue(controller.blocking)
        kotlinx.coroutines.withTimeout(20_000) { while (installed.isEmpty()) kotlinx.coroutines.delay(50) }
        assertEquals(1, installed.size)
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        Unit
    }
}
