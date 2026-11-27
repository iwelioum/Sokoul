package com.sokoul.pc.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokoul.pc.data.L
import com.sokoul.pc.theme.Palette
import com.sokoul.pc.theme.PanelType
import com.sokoul.pc.ui.PillButton

/**
 * The only screen while a required version waits (openspec/changes/forced-updates D4): the app downloads it at once
 * and hands it to Android. Back does not leave; the one button retries, or opens Android's permission when missing.
 */
@Composable
fun UpdateRequiredScreen(updates: UpdateController) {
    val version = updates.required?.versionName.orEmpty()
    val notes = updates.required?.notes?.takeIf { it.isNotBlank() }
    val button = remember { FocusRequester() }
    // While Android installs (no dialog once Sokoul is its own installer), there is nothing to press: the button
    // comes back only if nothing happened after a while (a cancelled dialog).
    val installing = (updates.state as? UpdateState.Installing)?.outcome == InstallOutcome.Started
    var waited by remember(updates.state) { mutableStateOf(false) }
    if (installing) LaunchedEffect(updates.state) { kotlinx.coroutines.delay(30_000); waited = true }
    val busy = updates.state is UpdateState.Downloading || updates.state is UpdateState.Checking || installing && !waited
    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Background)
            .testTag("update-required")
            // Nowhere to go back to: the old version is not offered any more.
            .onPreviewKeyEvent { it.key == Key.Back || it.key == Key.Escape },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 1000.dp).padding(horizontal = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                L("Update required", "Mise à jour obligatoire").text(),
                style = PanelType.Title.copy(fontSize = 48.sp, color = Palette.OnBackground, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.height(20.dp))
            BasicText(
                L("Sokoul $version replaces this version. It installs now, then Sokoul opens again.",
                    "Sokoul $version remplace cette version. Elle s'installe maintenant, puis Sokoul se rouvre.").text(),
                style = PanelType.Option.copy(fontWeight = FontWeight.Medium, color = Palette.Secondary, textAlign = TextAlign.Center),
            )
            notes?.let {
                Spacer(Modifier.height(16.dp))
                BasicText(it, style = PanelType.Callout.copy(fontSize = 25.sp, color = Palette.Secondary, textAlign = TextAlign.Center), maxLines = 3)
            }
            Spacer(Modifier.height(40.dp))
            BasicText(
                updates.summary(),
                Modifier.testTag("update-required-state"),
                style = PanelType.Callout.copy(fontSize = 25.sp, color = Palette.OnBackground, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.height(32.dp))
            if (!busy) {
                PillButton(
                    if (updates.state is UpdateState.Installing || updates.state is UpdateState.Failed) {
                        L("Try again", "Réessayer").text()
                    } else {
                        L("Install", "Installer").text()
                    },
                    onClick = { updates.installAvailable() },
                    modifier = Modifier.testTag("update-required-install"),
                    requester = button,
                )
                LaunchedEffect(Unit) { runCatching { button.requestFocus() } }
            }
        }
    }
}
