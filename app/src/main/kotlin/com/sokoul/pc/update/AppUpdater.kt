package com.sokoul.pc.update

import com.sokoul.pc.data.L
import java.io.File

/** How Android answered a verified file (Platform.installUpdate). */
enum class InstallOutcome { Started, NeedsPermission, WrongSigner, NotNewer, Failed, Unsupported }

/** Where the update check stands, for the Settings row and the launch notice. */
sealed interface UpdateState {
    /** This build carries no update key (a build for someone else): updates are never offered. */
    data object Off : UpdateState
    data object NotSignedIn : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** [required]: the signed manifest says this device must install it before anything else (forced-updates). */
    data class Available(val manifest: UpdateManifest, val required: Boolean = false) : UpdateState
    data class Downloading(val manifest: UpdateManifest) : UpdateState
    data class Installing(val manifest: UpdateManifest, val outcome: InstallOutcome) : UpdateState
    data class Failed(val message: L) : UpdateState
}

/** What the updater needs from the account (SokoulAccount): the signed manifest and the file, both over the session. */
interface UpdateSource {
    fun signedIn(): Boolean
    /** The signed manifest, null when none is published; throws on a network or server failure. */
    suspend fun manifest(app: String): SignedManifest?
    /** Writes the published file to [target]; throws on failure. */
    suspend fun download(app: String, target: File)
}

/** The server answered that it serves no updates at all (an older home server): not a network failure. */
class NoUpdatesHere : Exception("not_found")

/**
 * The device side of signed updates (openspec/changes/updates-and-recovery D4). An update is offered only when the
 * manifest's signature verifies against [publicKey], built into the app, and its version code is higher than
 * [installedCode]. The file is kept only when its size and SHA-256 match the manifest; the platform then checks that
 * its signer is the installed app's before Android installs it.
 */
class AppUpdater(
    private val source: UpdateSource,
    private val publicKey: String?,
    private val installedCode: Int,
    private val cacheDir: File,
    private val app: String = "tv",
) {
    suspend fun check(): UpdateState {
        if (publicKey.isNullOrBlank()) return UpdateState.Off
        if (!source.signedIn()) return UpdateState.NotSignedIn
        val signed = try {
            source.manifest(app)
        } catch (_: NoUpdatesHere) {
            return UpdateState.Failed(L("This server does not offer updates yet.", "Ce serveur ne propose pas encore de mises à jour."))
        } catch (_: Exception) {
            return UpdateState.Failed(L("The server did not answer.", "Le serveur n'a pas répondu."))
        } ?: return UpdateState.UpToDate
        val manifest = UpdateSigning.verify(signed, publicKey)
            ?: return UpdateState.Failed(L("The published version is not signed by you: it is ignored.", "La version publiée n'est pas signée par vous : elle est ignorée."))
        if (manifest.app != app) return UpdateState.UpToDate
        return if (manifest.versionCode > installedCode) {
            UpdateState.Available(manifest, required = installedCode < manifest.minVersionCode)
        } else {
            UpdateState.UpToDate
        }
    }

    /** Downloads and checks the file; null with [onFailed] told why when it does not match the manifest. */
    suspend fun fetch(manifest: UpdateManifest, onFailed: (L) -> Unit): File? {
        val folder = File(cacheDir, "updates").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val target = File(folder, "sokoul-update.apk")
        try {
            source.download(app, target)
        } catch (_: Exception) {
            onFailed(L("The download stopped.", "Le téléchargement s'est arrêté."))
            target.delete()
            return null
        }
        if (target.length() != manifest.size || UpdateSigning.sha256Hex(target) != manifest.sha256) {
            target.delete()
            onFailed(L("The file does not match the signed version: it was deleted.", "Le fichier ne correspond pas à la version signée : il a été supprimé."))
            return null
        }
        return target
    }
}
