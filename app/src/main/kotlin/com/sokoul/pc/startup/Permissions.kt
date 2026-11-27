package com.sokoul.pc.startup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokoul.pc.data.L
import com.sokoul.pc.theme.Palette
import com.sokoul.pc.theme.PanelType
import com.sokoul.pc.ui.PillButton
import kotlinx.coroutines.delay

/** One Android permission the person grants on a system page (openspec/changes/startup-permissions). */
data class PermissionNeed(val id: String, val title: L, val why: L, val required: Boolean)

object StartupPermissions {
    const val ASKED_SETTING = "startup.permissions_asked"

    /**
     * The needs the startup screen lists, or empty to go straight to the intro: every missing one the person was
     * never asked about (a permission added by an update is offered once), and all missing ones when a required one
     * is missing (it was withdrawn in Android's settings). [asked]: the ids already shown.
     */
    fun toAsk(needs: List<PermissionNeed>, granted: (String) -> Boolean, asked: Set<String>): List<PermissionNeed> {
        val missing = needs.filterNot { granted(it.id) }
        return when {
            missing.any { it.required } -> missing
            missing.any { it.id !in asked } -> missing
            else -> emptyList()
        }
    }

    /** The stored list of ids already shown (setting [ASKED_SETTING]); the first version stored "1". */
    fun askedOf(stored: String?): Set<String> =
        stored?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() && it != "1" }?.toSet()
            ?: emptySet()

    /** Continuer is offered once every required need is granted, or cannot be asked on this device. */
    fun canContinue(needs: List<PermissionNeed>, granted: (String) -> Boolean, unavailable: Set<String>): Boolean =
        needs.filter { it.required }.all { granted(it.id) || it.id in unavailable }
}

/**
 * The first screen after an install (before the intro): each permission with why it is needed, its button opening
 * Android's page, and Continuer once the required ones are granted. The rows follow what the person did in Android's
 * settings by themselves (checked every half second while the screen shows).
 */
@Composable
fun PermissionsScreen(
    needs: List<PermissionNeed>,
    granted: (String) -> Boolean,
    request: (String) -> Boolean,
    onDone: () -> Unit,
) {
    var tick by remember { mutableStateOf(0) }
    var unavailable by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) { while (true) { delay(500); tick++ } }
    @Suppress("UNUSED_EXPRESSION") tick // re-read the grants on each tick
    val state = needs.associate { it.id to granted(it.id) }
    val allowed = StartupPermissions.canContinue(needs, { state[it] == true }, unavailable)
    val optionalLeft = needs.any { !it.required && state[it.id] != true }
    val firstMissing = needs.firstOrNull { state[it.id] != true && it.id !in unavailable }
    val requesters = remember(needs) { needs.associate { it.id to FocusRequester() } }
    val continueRequester = remember { FocusRequester() }
    // Focus on what to do next: the first permission left, then Continuer.
    LaunchedEffect(firstMissing?.id, allowed) {
        runCatching { (firstMissing?.let { requesters[it.id] } ?: continueRequester).requestFocus() }
    }

    Box(Modifier.fillMaxSize().background(Palette.Background).testTag("permissions"), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 1200.dp).padding(horizontal = 64.dp)) {
            BasicText(L("Before you start", "Avant de commencer").text(), style = PanelType.Title.copy(fontSize = 48.sp, color = Palette.OnBackground))
            Spacer(Modifier.height(16.dp))
            BasicText(
                L("Sokoul needs these permissions from Android. Each button opens the right page; come back here after.",
                    "Sokoul a besoin de ces autorisations d'Android. Chaque bouton ouvre la bonne page ; revenez ici ensuite.").text(),
                style = PanelType.Option.copy(fontWeight = FontWeight.Medium, color = Palette.Secondary),
            )
            Spacer(Modifier.height(48.dp))
            needs.forEach { need ->
                val ok = state[need.id] == true
                Row(Modifier.fillMaxWidth().padding(vertical = 18.dp).testTag("permission-${need.id}"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            need.title.text() + if (need.required) "" else "  ·  " + L("recommended", "recommandé").text(),
                            style = PanelType.Option.copy(color = Palette.OnBackground),
                        )
                        Spacer(Modifier.height(6.dp))
                        BasicText(need.why.text(), style = PanelType.Callout.copy(fontSize = 25.sp, color = Palette.Secondary))
                    }
                    Spacer(Modifier.width(32.dp))
                    when {
                        ok -> BasicText("✓  " + L("Allowed", "Autorisé").text(), style = PanelType.Option.copy(color = Palette.OnBackground))
                        need.id in unavailable -> BasicText(L("Not on this device", "Absent de cet appareil").text(), style = PanelType.Callout.copy(fontSize = 25.sp, color = Palette.Secondary))
                        else -> PillButton(
                            L("Allow", "Autoriser").text(),
                            onClick = { if (!request(need.id)) unavailable = unavailable + need.id },
                            requester = requesters.getValue(need.id),
                        )
                    }
                }
            }
            Spacer(Modifier.height(48.dp))
            if (allowed) {
                PillButton(
                    if (optionalLeft) L("Later", "Plus tard").text() else L("Continue", "Continuer").text(),
                    onClick = onDone,
                    modifier = Modifier.testTag("permissions-continue"),
                    requester = continueRequester,
                )
            } else {
                BasicText(
                    L("Updates are required: allow installing them to go on.", "Les mises à jour sont obligatoires : autorisez leur installation pour continuer.").text(),
                    style = PanelType.Callout.copy(fontSize = 25.sp, color = Palette.Secondary),
                )
            }
        }
    }
}
