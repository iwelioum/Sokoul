package com.sokoul.pc.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sokoul.pc.data.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The update check and install that the screens show (Réglages › Outils, the index). One at a time: a press while a
 * check or a download runs does nothing.
 */
class UpdateController(
    private val updater: AppUpdater,
    private val scope: CoroutineScope,
    private val install: (java.io.File) -> InstallOutcome,
    /** False on the PC: a version is only announced there, never downloaded (it is the TV's APK). */
    private val canInstall: Boolean = true,
) {
    var state: UpdateState by mutableStateOf(UpdateState.Off)
        private set
    private var job: Job? = null

    /** Asks the home server; at launch and from the Settings row. */
    fun check() {
        if (job?.isActive == true) return
        job = scope.launch {
            state = UpdateState.Checking
            state = updater.check()
        }
    }

    /** Downloads, verifies and hands the file to the platform; the Settings row's press when a version is offered. */
    fun installAvailable() {
        if (!canInstall) return
        val manifest = (state as? UpdateState.Available)?.manifest ?: (state as? UpdateState.Installing)?.manifest ?: return
        if (job?.isActive == true) return
        job = scope.launch {
            state = UpdateState.Downloading(manifest)
            val file = updater.fetch(manifest) { state = UpdateState.Failed(it) } ?: return@launch
            state = UpdateState.Installing(manifest, install(file))
        }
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
            InstallOutcome.Started -> L("Confirm on the screen Android shows", "Confirmez sur l'écran d'Android").text()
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
        get() = canInstall && state is UpdateState.Available ||
            (state as? UpdateState.Installing)?.outcome.let { it == InstallOutcome.NeedsPermission || it == InstallOutcome.Failed }
}
