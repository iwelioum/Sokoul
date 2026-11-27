package com.sokoul.pc.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sokoul.pc.data.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The update check and install that the screens show (Réglages › Outils, and the blocking screen of a required
 * version, openspec/changes/forced-updates). One at a time: a press while a check or a download runs does nothing.
 */
class UpdateController(
    private val updater: AppUpdater,
    private val scope: CoroutineScope,
    private val install: (java.io.File) -> InstallOutcome,
    /** False on the PC: a version is only announced there, never downloaded (it is the TV's APK). */
    private val canInstall: Boolean = true,
    /** True while a video plays: a required version waits for the player to close before it takes over. */
    private val busy: () -> Boolean = { false },
    private val busyPollMs: Long = 15_000L,
) {
    var state: UpdateState by mutableStateOf(UpdateState.Off)
        private set

    /**
     * The version this device must install before anything else; it stays through the download, a failure or a
     * cancelled Android dialog, and goes only when a later check finds nothing newer.
     */
    var required: UpdateManifest? by mutableStateOf(null)
        private set

    /** True while the whole app gives way to the update screen (never over a video that plays). */
    val blocking: Boolean get() = canInstall && required != null && !busy()

    private var job: Job? = null
    private var periodic: Job? = null

    /** Asks the server; at launch, every [CHECK_EVERY_MS], and from the Settings row. */
    fun check() {
        if (job?.isActive == true) return
        job = scope.launch {
            state = UpdateState.Checking
            val result = updater.check()
            state = result
            when {
                result is UpdateState.Available && result.required -> required = result.manifest
                result is UpdateState.UpToDate -> required = null
            }
            // A required version starts downloading at once: nothing to choose.
            if (canInstall) required?.let { startInstall(it) }
        }
    }

    /** Checks again every few hours while the app stays open (a TV is rarely closed). */
    fun startPeriodicChecks() {
        if (periodic?.isActive == true) return
        periodic = scope.launch {
            while (true) {
                delay(CHECK_EVERY_MS)
                if (job?.isActive != true && state !is UpdateState.Installing) check()
            }
        }
    }

    /** Downloads, verifies and hands the file to the platform; the Settings row's press, or the update screen's. */
    fun installAvailable() {
        if (!canInstall) return
        val manifest = required ?: (state as? UpdateState.Available)?.manifest ?: (state as? UpdateState.Installing)?.manifest ?: return
        if (job?.isActive == true) return
        job = scope.launch { startInstall(manifest) }
    }

    private suspend fun startInstall(manifest: UpdateManifest) {
        state = UpdateState.Downloading(manifest)
        val file = updater.fetch(manifest) { state = UpdateState.Failed(it) } ?: return
        // Installing replaces the running app: a film in progress finishes first.
        while (busy()) delay(busyPollMs)
        state = UpdateState.Installing(manifest, install(file))
    }

    /** What the row says now. */
    fun summary(): String = when (val s = state) {
        UpdateState.Off -> L("Not offered on this build", "Non proposée sur cette version").text()
        UpdateState.NotSignedIn -> L("Sign in to your Sokoul server", "Connectez-vous à votre serveur Sokoul").text()
        UpdateState.Checking -> L("Checking…", "Vérification…").text()
        UpdateState.UpToDate -> L("Up to date", "À jour").text()
        is UpdateState.Available -> if (canInstall) {
            L("Version ${s.manifest.versionName} available", "Version ${s.manifest.versionName} disponible").text()
        } else {
            L("Version ${s.manifest.versionName}: update with .\\tools\\install-desktop.ps1", "Version ${s.manifest.versionName} : mettez à jour avec .\\tools\\install-desktop.ps1").text()
        }
        is UpdateState.Downloading -> L("Downloading ${s.manifest.versionName}…", "Téléchargement de la ${s.manifest.versionName}…").text()
        is UpdateState.Installing -> when (s.outcome) {
            InstallOutcome.Started -> L("Installing… Sokoul restarts by itself, or confirm on the screen Android shows", "Installation… Sokoul redémarre, ou confirmez sur l'écran d'Android").text()
            InstallOutcome.NeedsPermission -> L("Allow Sokoul to install apps, then press again", "Autorisez Sokoul à installer des applis, puis appuyez à nouveau").text()
            InstallOutcome.WrongSigner -> L("Refused: not signed like this app", "Refusée : pas signée comme cette appli").text()
            InstallOutcome.NotNewer -> L("Up to date", "À jour").text()
            InstallOutcome.Failed -> L("The installation did not start", "L'installation n'a pas démarré").text()
            InstallOutcome.Unsupported -> L("Update with .\\tools\\install-desktop.ps1", "Mettez à jour avec .\\tools\\install-desktop.ps1").text()
        }
        is UpdateState.Failed -> s.message.text()
    }

    /** True when a press installs (or retries installing) the offered version. */
    val offersInstall: Boolean
        get() = canInstall && (state is UpdateState.Available || required != null && state !is UpdateState.Downloading ||
            (state as? UpdateState.Installing)?.outcome.let { it == InstallOutcome.NeedsPermission || it == InstallOutcome.Failed })

    companion object {
        const val CHECK_EVERY_MS = 6 * 3_600_000L
    }
}
