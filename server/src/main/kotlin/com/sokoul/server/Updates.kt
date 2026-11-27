package com.sokoul.server

import com.sokoul.pc.update.SignedManifest
import com.sokoul.pc.update.UpdateManifest
import com.sokoul.pc.update.UpdateSigning
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.PrivateKey

/**
 * The published app versions (openspec/changes/updates-and-recovery D4), one folder per app under `<dataDir>/updates`:
 * the file, `manifest.json` (the signed text, byte for byte) and `manifest.sig`. The server only serves them; the
 * owner's key signs them with `server sign-update`, and the device checks the signature against its built-in key.
 */
class Updates(private val root: File) {
    data class Published(val file: String, val manifest: UpdateManifest)

    /** [required]: every device below [code] must install it before going on (forced-updates); false = offered only. */
    fun publish(
        app: String, apk: File, version: String, code: Int, notes: String?, key: PrivateKey,
        nowMillis: Long = System.currentTimeMillis(), required: Boolean = true,
    ): Published {
        require(app in APPS) { "Unknown app: $app" }
        val folder = File(root, app).apply { mkdirs() }
        val name = "sokoul-$app-$version.apk"
        // The same rule file() applies: a version that would not be served (or would leave the folder) is refused here.
        require(NAME.matches(name) && code == UpdateSigning.versionCode(version)) { "Version must be like 1.2.3 and match its code: $version, $code" }
        val tmp = File(folder, ".$name.tmp")
        apk.copyTo(tmp, overwrite = true)
        val manifest = UpdateManifest(app, version, code, name, tmp.length(), UpdateSigning.sha256Hex(tmp), notes?.take(500), nowMillis, if (required) code else 0)
        val signed = UpdateSigning.sign(manifest, key)
        Files.move(tmp.toPath(), File(folder, name).toPath(), StandardCopyOption.REPLACE_EXISTING)
        // The signed manifest last, in one file (signature line, then the manifest's exact text) swapped in one move:
        // a device never sees a manifest whose file is not in place, nor a manifest with another one's signature.
        val signedTmp = File(folder, ".$SIGNED.tmp").apply { writeText(signed.signature + "\n" + signed.manifest, Charsets.UTF_8) }
        Files.move(signedTmp.toPath(), File(folder, SIGNED).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        File(folder, "manifest.json").delete(); File(folder, "manifest.sig").delete() // the two-file layout of 1.1.0's first build
        // Older files go: the manifest names the only one a device may take.
        folder.listFiles { f -> f.isFile && f.name.endsWith(".apk") && f.name != name }?.forEach { it.delete() }
        return Published(name, manifest)
    }

    /** The newest signed manifest for [app], or null when nothing is published. */
    fun current(app: String): SignedManifest? {
        if (app !in APPS) return null
        val folder = File(root, app)
        val text = File(folder, SIGNED).takeIf { it.isFile }?.readText(Charsets.UTF_8) ?: return null
        val cut = text.indexOf('\n').takeIf { it > 0 } ?: return null
        return SignedManifest(text.substring(cut + 1), text.substring(0, cut).trim())
    }

    /** The file the current manifest names; null when absent or when the name would leave the folder. */
    fun file(app: String): File? {
        val text = current(app)?.manifest ?: return null
        val name = runCatching { json.decodeFromString(UpdateManifest.serializer(), text).file }.getOrNull() ?: return null
        if (!NAME.matches(name)) return null
        return File(File(root, app), name).takeIf { it.isFile }
    }

    companion object {
        val APPS = setOf("tv")
        private const val SIGNED = "manifest.signed"
        private val NAME = Regex("^sokoul-[a-z]+-[0-9.]+\\.apk$")
        private val json = Json { ignoreUnknownKeys = true }
    }
}
