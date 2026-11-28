package com.sokoul.pc.live.sport

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokoul.iptv.data.sport.EventStatus
import com.sokoul.iptv.data.sport.F1Session
import com.sokoul.iptv.data.sport.F1SessionKind
import com.sokoul.iptv.data.sport.F1Weekend
import com.sokoul.iptv.data.sport.SpoilerPolicy
import com.sokoul.pc.data.L
import com.sokoul.pc.theme.Metrics
import com.sokoul.pc.theme.Palette
import com.sokoul.pc.theme.Type
import com.sokoul.pc.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun sessionLabel(kind: F1SessionKind): String = when (kind) {
    F1SessionKind.Practice1 -> L("Practice 1", "Essais libres 1").text()
    F1SessionKind.Practice2 -> L("Practice 2", "Essais libres 2").text()
    F1SessionKind.Practice3 -> L("Practice 3", "Essais libres 3").text()
    F1SessionKind.SprintQualifying -> L("Sprint qualifying", "Qualifications sprint").text()
    F1SessionKind.Sprint -> L("Sprint", "Course sprint").text()
    F1SessionKind.Qualifying -> L("Qualifying", "Qualifications").text()
    F1SessionKind.Race -> L("Race", "Course").text()
    F1SessionKind.Other -> L("Session", "Séance").text()
}

private fun sessionTime(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d · HH:mm"))
        .replaceFirstChar { it.uppercase() }

private fun statusLabel(s: F1Session): String = when (s.status) {
    EventStatus.Live, EventStatus.HalfTime -> L("Live", "En direct").text()
    EventStatus.Finished -> L("Finished", "Terminé").text()
    EventStatus.Postponed -> L("Postponed", "Reporté").text()
    EventStatus.Scheduled -> sessionTime(s.start)
}

/** The weekend's sessions as cards, in the order they are run; OK opens a session's classification. */
@Composable
internal fun Formula1Row(
    weekend: F1Weekend, spoilers: SpoilerPolicy, returnTo: String?, returnFocus: FocusRequester, onOpen: (F1Session) -> Unit,
) {
    CardRow(weekend.name, weekend.sessions, key = { it.id }, testTag = "row-formula1") { _, s ->
        val own = remember { FocusRequester() }
        Column(Modifier.width(F1_CARD_W), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FocusCard(F1_CARD_W, F1_CARD_H, { onOpen(s) }, tag = "f1-${s.id}", requester = if (s.id == returnTo) returnFocus else own) {
                Box(Modifier.fillMaxSize().background(Color(0xFF1C1C1E)).padding(18.dp)) {
                    Label(statusLabel(s), Type.Body.copy(fontWeight = FontWeight.Bold), Palette.Secondary, Modifier.align(Alignment.TopStart), maxLines = 1)
                    Label(sessionLabel(s.kind), Type.RowTitle.copy(fontSize = 40.sp), modifier = Modifier.align(Alignment.CenterStart), maxLines = 2)
                    // The leader once run, never over a result the viewer asked not to see.
                    val leader = s.classification.firstOrNull()?.takeUnless { spoilers.hides(s.id, s.status.started) }
                    leader?.let { Label("1. ${it.driver}", Type.Body, Palette.Secondary, Modifier.align(Alignment.BottomStart), maxLines = 1) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Label(listOfNotNull("Formule 1", weekend.circuit).joinToString(" · "), Type.Body, Palette.Secondary, maxLines = 1)
        }
    }
}

/** A session: when, where, and the order of the drivers once it has been run. */
@Composable
internal fun Formula1Panel(weekend: F1Weekend, session: F1Session, spoilers: SpoilerPolicy, onReveal: () -> Unit, onClose: () -> Unit) {
    val hidden = spoilers.hides(session.id, session.status.started)
    Box(
        Modifier.fillMaxSize().background(Color(0xB3000000))
            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false },
        contentAlignment = Alignment.Center,
    ) {
        TvPanel(
            sessionLabel(session.kind), listOfNotNull(weekend.name, statusLabel(session), weekend.place).joinToString(" · "),
            Modifier.testTag("f1-panel"), width = 900.dp, height = 960.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).clip(RoundedCornerShape(12.dp)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    hidden -> TvActionRow(L("Show the result", "Afficher le résultat").text(), null, Modifier.testTag("f1-reveal")) { onReveal() }
                    session.classification.isEmpty() -> TvActionRow(
                        if (session.status == EventStatus.Scheduled) L("Not run yet", "Pas encore courue").text()
                        else L("No classification given", "Aucun classement communiqué").text(),
                        null,
                    ) { onClose() }
                    else -> session.classification.forEach { p -> TvActionRow("${p.position}.  ${p.driver}", null) {} }
                }
                Label(
                    L("Data: ", "Données : ").text() + weekend.provenance.provider, Type.Body, Palette.Secondary,
                    Modifier.padding(start = Metrics.PageMargin / 4, top = 12.dp), maxLines = 1,
                )
            }
        }
    }
}

private val F1_CARD_W = 420.dp
private val F1_CARD_H = 236.dp
