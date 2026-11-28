package com.sokoul.pc.live.sport

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.sokoul.iptv.data.sport.RosterPlayer
import com.sokoul.iptv.data.sport.TeamGame
import com.sokoul.iptv.data.sport.TeamSheet
import com.sokoul.iptv.data.sport.TeamSheets
import com.sokoul.pc.data.L
import com.sokoul.pc.ui.TvActionRow
import com.sokoul.pc.ui.TvPanel
import com.sokoul.pc.ui.TvPanelNotice
import com.sokoul.pc.ui.TvSectionLabel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class TeamRef(val league: SportLeague, val id: String, val name: String)

private val POSITIONS = mapOf(
    "Goalkeeper" to L("Goalkeeper", "Gardien"), "Defender" to L("Defender", "Défenseur"),
    "Midfielder" to L("Midfielder", "Milieu"), "Forward" to L("Forward", "Attaquant"),
    "Guard" to L("Guard", "Arrière"), "Center" to L("Center", "Pivot"),
)

/** "Gardien · 28 ans"; in basketball a forward is an "ailier". An unlisted position keeps the provider's word. */
internal fun playerLine(p: RosterPlayer, kind: SportKind): String? {
    val position = p.position?.let { given ->
        if (kind == SportKind.Basketball && given == "Forward") L("Forward", "Ailier").text() else POSITIONS[given]?.text() ?: given
    }
    return listOfNotNull(position, p.age?.let { L("$it years", "$it ans").text() }).joinToString(" · ").takeIf { it.isNotEmpty() }
}

private fun gameLine(g: TeamGame, hidden: Boolean): String =
    if (g.played && !hidden && g.homeScore != null && g.awayScore != null) "${g.home} ${g.homeScore} – ${g.awayScore} ${g.away}" else "${g.home} – ${g.away}"

private fun gameDate(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d MMM · HH:mm")).replaceFirstChar { it.uppercase() }

/** A team's calendar and squad over the page. In spoiler-free mode the results keep their scores until asked. */
@Composable
internal fun TeamPanel(team: TeamRef, sheets: TeamSheets, spoilerFree: Boolean, onClose: () -> Unit) {
    val loaded by produceState<TeamSheet?>(null, team.id, team.league) { value = sheets.load(team.league, team.id) }
    var revealed by remember(team.id) { mutableStateOf(false) }
    val hidden = spoilerFree && !revealed
    // The loading row goes away when the sheet arrives, and its focus went to the page behind: asked back each time.
    val rows = remember { FocusRequester() }
    LaunchedEffect(loaded) {
        withFrameNanos { }
        withFrameNanos { }
        runCatching { rows.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xB3000000))
            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false },
        contentAlignment = Alignment.Center,
    ) {
        TvPanel(team.name, team.league.label, Modifier.testTag("team-panel"), width = 900.dp, height = 960.dp) {
            Column(Modifier.focusRequester(rows).focusGroup().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val sheet = loaded
                if (sheet == null) {
                    TvPanelNotice(L("Loading the team…", "Chargement de l'équipe…").text())
                    TvActionRow(L("Close", "Fermer").text(), null) { onClose() }
                } else if (sheet.empty) {
                    TvActionRow(L("Nothing is given for this team", "Rien n'est communiqué pour cette équipe").text(), null) { onClose() }
                } else {
                    if (sheet.next.isNotEmpty()) {
                        TvSectionLabel(L("NEXT GAMES", "PROCHAINS MATCHS").text())
                        sheet.next.forEach { TvActionRow(gameLine(it, true), gameDate(it.date)) {} }
                    }
                    if (sheet.results.isNotEmpty()) {
                        TvSectionLabel(L("RESULTS", "RÉSULTATS").text(), Modifier.padding(top = 12.dp))
                        if (hidden) TvActionRow(L("Show the scores", "Afficher les scores").text(), null, Modifier.testTag("team-reveal")) { revealed = true }
                        sheet.results.forEach { TvActionRow(gameLine(it, hidden), gameDate(it.date)) {} }
                    }
                    if (sheet.players.isNotEmpty()) {
                        TvSectionLabel(L("SQUAD", "EFFECTIF").text(), Modifier.padding(top = 12.dp))
                        sheet.players.forEach { p ->
                            TvActionRow(p.name, playerLine(p, team.league.kind), trailing = p.jersey) {}
                        }
                    }
                    TvSectionLabel(L("Data: ", "Données : ").text() + sheet.provenance.provider, Modifier.padding(top = 12.dp))
                }
            }
        }
    }
}
