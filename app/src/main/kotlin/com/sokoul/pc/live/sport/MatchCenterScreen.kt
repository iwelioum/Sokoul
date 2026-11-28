package com.sokoul.pc.live.sport

import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokoul.desktop.data.Channel
import com.sokoul.desktop.data.Program
import com.sokoul.iptv.data.sport.EventStatus
import com.sokoul.iptv.data.sport.KeyEventKind
import com.sokoul.iptv.data.sport.MatchDetail
import com.sokoul.iptv.data.sport.PastGame
import com.sokoul.iptv.data.sport.Sourced
import com.sokoul.iptv.data.sport.SpoilerPolicy
import com.sokoul.iptv.data.sport.SportProviderEngine
import com.sokoul.pc.data.L
import com.sokoul.pc.live.ChannelLogo
import com.sokoul.pc.live.TvCatalog
import com.sokoul.pc.theme.Metrics
import com.sokoul.pc.theme.Palette
import com.sokoul.pc.theme.Type
import com.sokoul.pc.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Whether a match's score and events are hidden for the profile (spoiler-free mode); SportHome provides it. */
internal val LocalSportSpoilers = staticCompositionLocalOf<(SportMatch) -> Boolean> { { false } }

/** The score may be shown: the match has one, and spoiler-free mode does not hide it. */
@Composable
internal fun SportMatch.showsScore(): Boolean = scored && !LocalSportSpoilers.current(this)

/** A scoreboard match's state in the Sports Center's words. */
internal fun SportMatch.eventStatus(): EventStatus = when (state) {
    MatchState.Upcoming -> EventStatus.Scheduled
    MatchState.Live -> EventStatus.Live
    MatchState.Finished -> EventStatus.Finished
    MatchState.Off -> EventStatus.Postponed
}

/**
 * The Match Center (openspec sports-center): one screen for before, during and after a match. Before: kick-off, where
 * to watch with how sure Sokoul is, head-to-head and form. During: score, clock, key events and the channel. After:
 * result, events and statistics. Everything comes from the provider named at the bottom; what it does not give is not
 * shown. Monochrome, as the rest of Sokoul (DESIGN.md).
 */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun MatchCenterScreen(
    m: SportMatch,
    engine: SportProviderEngine,
    spoilers: SpoilerPolicy,
    /** The owner's channels that may show it: guide hits and sports channels with what they show now. */
    candidates: List<Pair<Channel, Program?>>,
    chosenChannel: String?,
    onReveal: () -> Unit,
    onSpoilerFree: (Boolean) -> Unit,
    onChooseChannel: (Channel) -> Unit,
    onChannel: (Channel) -> Unit,
    onWhereToWatch: () -> Unit,
    onClose: () -> Unit,
    favourites: com.sokoul.iptv.data.sport.FavouriteTeams = com.sokoul.iptv.data.sport.FavouriteTeams(),
    onFollow: (String) -> Unit = {},
    /** Whether a reminder is set for this channel at kick-off; null when this screen cannot set one. */
    reminded: ((Channel) -> Boolean)? = null,
    onRemind: (Channel) -> Unit = {},
    /** The score bar over the channel: on or off, and its delay in seconds; null hides both rows. */
    scoreBar: Pair<Boolean, Int>? = null,
    onScoreBar: (Boolean) -> Unit = {},
    onScoreDelay: (Int) -> Unit = {},
    /** Opens a team's page, by the provider's id for it. */
    onTeam: (String, String) -> Unit = { _, _ -> },
) {
    var refresh by remember { mutableIntStateOf(0) }
    val loaded by produceState<Sourced<MatchDetail>?>(null, m.id, refresh) {
        value = runCatching { engine.detail(m.league, m.id, force = refresh > 0) }.getOrNull()
    }
    // A live match follows itself: the engine keeps a live detail 20 s.
    LaunchedEffect(m.id, loaded?.value?.event?.status) {
        if (loaded?.value?.event?.status?.inPlay == true) { kotlinx.coroutines.delay(SportProviderEngine.LIVE_TTL_MS); refresh++ }
    }
    val hidden = spoilers.hides(m.id, m.eventStatus().started)
    val detail = loaded?.value?.let(spoilers::detail)
    val status = detail?.event?.status ?: m.eventStatus()
    val ranked = remember(m.id, candidates, chosenChannel) { ChannelMatcher.rank(m, candidates, chosenChannel).distinctBy { mainFeed(it.channel.name) }.take(MAX_CHANNELS) }
    val first = remember { FocusRequester() }
    // Once the button is composed: asked at once, the focus went nowhere on the TV.
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        runCatching { first.requestFocus() }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Palette.Background).testTag("match-center")
            // The page is still underneath: the remote stays on this screen until Back.
            .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()
            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false },
    ) {
        // Held upright (phone, tablet), the match goes above and the panel under it: side by side they overlapped.
        val upright = maxHeight > maxWidth
        val panelWidth = if (upright) maxWidth - 32.dp else minOf(860.dp, maxWidth * 0.5f)
        val panelHeight = if (upright) maxHeight * 0.46f else minOf(900.dp, maxHeight - 32.dp)
        Column(
            if (upright) Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp)
            else Modifier.align(Alignment.TopStart).padding(start = Metrics.PageMargin, top = 140.dp).width(minOf(720.dp, maxWidth * 0.45f)),
            verticalArrangement = Arrangement.spacedBy(if (upright) 10.dp else 18.dp),
        ) {
            Label(m.league.label.uppercase(), Type.Meta.copy(fontWeight = FontWeight.Bold), Palette.Secondary, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Art(m.home.logo, Modifier.size(120.dp), scale = ContentScale.Fit, placeholder = Color.Transparent)
                val shownScore = detail?.event?.let { e -> e.home.score?.let { h -> e.away.score?.let { a -> "$h – $a" } } }
                    ?: if (m.showsScore()) "${m.home.score ?: "–"} – ${m.away.score ?: "–"}" else null
                Label(shownScore ?: if (hidden) "· · ·" else "–", Type.RowTitle.copy(fontSize = 96.sp, fontWeight = FontWeight.Black),
                    modifier = Modifier.testTag("match-center-score"), maxLines = 1)
                Art(m.away.logo, Modifier.size(120.dp), scale = ContentScale.Fit, placeholder = Color.Transparent)
            }
            Label(m.title, Type.RowTitle.copy(fontSize = 48.sp), maxLines = 2)
            Label(listOfNotNull(stateLine(status, detail?.event?.clock ?: m.clock.takeUnless { hidden }, m.start), m.venue).joinToString(" · "),
                Type.Meta, Palette.Secondary, maxLines = 1)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                PillButton(L("Where to watch", "Où regarder").text(), onWhereToWatch, Modifier.testTag("match-center-where"), first)
                if (hidden) PillButton(L("Show the score", "Afficher le score").text(), onReveal, Modifier.testTag("match-center-reveal"))
                PillButton(
                    if (spoilers.enabled) L("Scores: hidden", "Scores : masqués").text() else L("Scores: shown", "Scores : affichés").text(),
                    { onSpoilerFree(!spoilers.enabled) }, Modifier.testTag("match-center-spoilers"),
                )
            }
            // Where the data comes from, always: a guess is never shown as a fact.
            loaded?.let { s ->
                val at = Instant.ofEpochMilli(s.fetchedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
                Label(L("Data: ${s.provider} · $at", "Données : ${s.provider} · $at").text() + if (s.stale) L(" · not updated", " · non actualisées").text() else "",
                    Type.Body, Palette.Secondary, Modifier.testTag("match-center-provenance"), maxLines = 1)
            }
        }
        TvPanel(
            when {
                status == EventStatus.Scheduled -> L("Before the match", "Avant le match").text()
                status.inPlay -> L("Live", "En direct").text()
                else -> L("After the match", "Après le match").text()
            },
            null,
            (if (upright) Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp) else Modifier.align(Alignment.CenterEnd).padding(end = 60.dp))
                .testTag("match-center-panel"),
            width = panelWidth, height = panelHeight,
            modal = false,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (status != EventStatus.Finished) Channels(ranked, onChannel, onChooseChannel)
                // Told a minute before kick-off, on the channel most likely to show it. No score: nothing to spoil.
                val best = ranked.firstOrNull()?.channel
                if (status == EventStatus.Scheduled && reminded != null && best != null) {
                    val on = reminded(best)
                    TvActionRow(
                        if (on) L("Reminder set", "Rappel activé").text() else L("Remind me at kick-off", "Me le rappeler au coup d'envoi").text(),
                        TvCatalog.shortLabel(best.name), Modifier.testTag("match-center-remind"), trailing = if (on) "✓" else null,
                    ) { onRemind(best) }
                }
                if (status != EventStatus.Finished && scoreBar != null && !spoilers.enabled) {
                    val (on, seconds) = scoreBar
                    TvSectionLabel(L("SCORE OVER THE PICTURE", "SCORE SUR LA VIDÉO").text(), Modifier.padding(top = 12.dp))
                    TvActionRow(L("Show the score", "Afficher le score").text(), null, Modifier.testTag("match-center-bar"), trailing = if (on) "✓" else null) { onScoreBar(!on) }
                    if (on) TvActionRow(
                        L("Match my video", "Caler sur ma vidéo").text(),
                        L("The score waits for a picture that runs late", "Le score attend une image en retard").text(),
                        Modifier.testTag("match-center-delay"), trailing = "$seconds s",
                    ) { onScoreDelay(com.sokoul.iptv.data.sport.ScoreTimeline.next(seconds)) }
                }
                TvSectionLabel(L("YOUR TEAMS", "VOS ÉQUIPES").text(), Modifier.padding(top = 12.dp))
                listOf(m.home.name, m.away.name).forEach { team ->
                    val on = favourites.follows(m.league.kind, team)
                    TvActionRow(
                        if (on) L("Following $team", "Équipe suivie : $team").text() else L("Follow $team", "Suivre $team").text(),
                        null, Modifier.testTag("match-center-follow-$team"), trailing = if (on) "✓" else null,
                    ) { onFollow(team) }
                }
                detail?.event?.let { e ->
                    listOf(e.home, e.away).forEach { side ->
                        val id = side.id ?: return@forEach
                        TvActionRow(
                            L("Squad and games: ${side.name}", "Effectif et matchs : ${side.name}").text(),
                            null, Modifier.testTag("match-center-team-$id"),
                        ) { onTeam(id, side.name) }
                    }
                }
                if (loaded == null) TvPanelNotice(L("Loading the match…", "Chargement du match…").text())
                detail?.let { d ->
                    if (hidden) TvPanelNotice(L("Score and events hidden. Show the score to see them.", "Score et faits de jeu masqués. Affichez le score pour les voir.").text())
                    if (d.keyEvents.isNotEmpty()) {
                        TvSectionLabel(L("KEY MOMENTS", "TEMPS FORTS").text(), Modifier.padding(top = 12.dp))
                        d.keyEvents.forEach { k ->
                            val side = if (k.teamId == d.event.home.id) d.event.home.name else if (k.teamId == d.event.away.id) d.event.away.name else null
                            TvActionRow(listOfNotNull(k.minute, kindLabel(k.kind)).joinToString("  "),
                                listOfNotNull(k.player, k.other?.let { L("for $it", "pour $it").text().takeIf { k.kind == KeyEventKind.Substitution } }, side).joinToString(" · ")) {}
                        }
                    }
                    if (status == EventStatus.Finished && d.stats.isNotEmpty()) {
                        TvSectionLabel(L("STATISTICS", "STATISTIQUES").text(), Modifier.padding(top = 12.dp))
                        d.stats.take(MAX_STATS).forEach { s -> TvActionRow(statLabel(s.key, s.label), null, trailing = "${s.home ?: "–"}  –  ${s.away ?: "–"}") {} }
                    }
                    if (status == EventStatus.Scheduled) {
                        if (d.headToHead.isNotEmpty()) {
                            TvSectionLabel(L("HEAD TO HEAD", "CONFRONTATIONS").text(), Modifier.padding(top = 12.dp))
                            d.headToHead.forEach { g -> TvActionRow(pastLine(g), g.date?.let(::dayLine)) {} }
                        }
                        listOf(d.event.home, d.event.away).forEach { t ->
                            val games = d.form[t.id].orEmpty()
                            if (games.isNotEmpty()) TvActionRow(L("Form · ${t.name}", "Forme · ${t.name}").text(), games.mapNotNull { resultLabel(it.result) }.joinToString(" ")) {}
                        }
                    }
                    if (d.keyEvents.isEmpty() && d.stats.isEmpty() && d.headToHead.isEmpty() && !hidden && status != EventStatus.Scheduled)
                        TvPanelNotice(L("${d.event.provenance.provider} gives no detail for this match.", "${d.event.provenance.provider} ne donne pas de détail pour ce match.").text())
                }
                if (loaded != null && detail == null) TvPanelNotice(L("The match details are unavailable right now.", "Le détail du match est indisponible pour le moment.").text())
            }
        }
    }
}

@Composable
private fun Channels(ranked: List<ChannelCandidate>, onChannel: (Channel) -> Unit, onChoose: (Channel) -> Unit) {
    TvSectionLabel(L("ON YOUR CHANNELS", "SUR VOS CHAÎNES").text())
    if (ranked.isEmpty()) { TvPanelNotice(L("No channel of yours seems to show it.", "Aucune de vos chaînes ne semble le diffuser.").text()); return }
    ranked.forEach { c ->
        TvActionRow(
            TvCatalog.shortLabel(c.channel.name),
            listOfNotNull(confidenceLabel(c), c.program?.title).joinToString(" · "),
            Modifier.testTag("match-center-channel-${c.channel.id}")
                // Menu on a channel: "this match is on this channel", kept for the profile.
                .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onChoose(c.channel); true } else false },
            leading = { ChannelLogo(c.channel.name, c.channel.logo, Modifier.size(88.dp, 48.dp), guideId = c.channel.epgKey) },
        ) { onChannel(c.channel) }
    }
}

/** "Your choice", "Likely: both clubs in the guide", "Possible: usual broadcaster": the reason, never a certainty. */
internal fun confidenceLabel(c: ChannelCandidate): String {
    val why = c.reasons.firstOrNull()?.let(::reasonLabel)
    return when (c.confidence) {
        MatchConfidence.Chosen -> L("Your choice", "Votre choix").text()
        MatchConfidence.Likely -> L("Likely", "Probable").text() + (why?.let { L(": $it", " : $it").text() } ?: "")
        MatchConfidence.Possible -> L("Possible", "Possible").text() + (why?.let { L(": $it", " : $it").text() } ?: "")
    }
}

private fun reasonLabel(r: MatchReason): String = when (r) {
    MatchReason.ChosenByOwner -> L("your choice", "votre choix").text()
    MatchReason.BothClubsInGuide -> L("both clubs in the guide", "les deux clubs dans le guide").text()
    MatchReason.OneClubInGuide -> L("one club in the guide", "un club dans le guide").text()
    MatchReason.UsualBroadcaster -> L("usual broadcaster", "diffuseur habituel").text()
    MatchReason.CompetitionInGuide -> L("competition in the guide", "compétition dans le guide").text()
    MatchReason.DuringTheMatch -> L("at match time", "à l'heure du match").text()
    MatchReason.OutsideTheMatch -> L("not at match time", "pas à l'heure du match").text()
}

private fun kindLabel(k: KeyEventKind): String = when (k) {
    KeyEventKind.Goal -> L("Goal", "But").text()
    KeyEventKind.OwnGoal -> L("Own goal", "But contre son camp").text()
    KeyEventKind.PenaltyGoal -> L("Penalty scored", "Penalty marqué").text()
    KeyEventKind.PenaltyMissed -> L("Penalty missed", "Penalty manqué").text()
    KeyEventKind.YellowCard -> L("Yellow card", "Carton jaune").text()
    KeyEventKind.RedCard -> L("Red card", "Carton rouge").text()
    KeyEventKind.Substitution -> L("Substitution", "Remplacement").text()
    KeyEventKind.Other -> ""
}

private fun stateLine(status: EventStatus, clock: String?, start: Long): String = when (status) {
    EventStatus.Scheduled -> L("Kick-off ", "Coup d'envoi ").text() + Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d MMM · HH:mm"))
    EventStatus.Live -> L("Live", "En direct").text() + (clock?.let { " · $it" } ?: "")
    EventStatus.HalfTime -> L("Half-time", "Mi-temps").text()
    EventStatus.Finished -> L("Full time", "Terminé").text()
    EventStatus.Postponed -> L("Postponed", "Reporté").text()
}

/** W, D, L in the interface's language (V, N, D in French). */
private fun resultLabel(r: String?): String? = when (r) {
    "W" -> L("W", "V").text()
    "D" -> L("D", "N").text()
    "L" -> L("L", "D").text()
    else -> null
}

private fun pastLine(g: PastGame) = "${g.home} ${g.homeScore ?: "–"} – ${g.awayScore ?: "–"} ${g.away}"
private fun dayLine(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy"))

/** The statistic in the interface's language; one not listed keeps the provider's own words. */
private fun statLabel(key: String, given: String): String = STAT_LABELS[key]?.text() ?: given

private val STAT_LABELS = mapOf(
    "possessionPct" to L("Possession", "Possession"),
    "totalShots" to L("Shots", "Tirs"),
    "shotsOnTarget" to L("Shots on target", "Tirs cadrés"),
    "wonCorners" to L("Corners", "Corners"),
    "foulsCommitted" to L("Fouls", "Fautes"),
    "yellowCards" to L("Yellow cards", "Cartons jaunes"),
    "redCards" to L("Red cards", "Cartons rouges"),
    "offsides" to L("Offsides", "Hors-jeu"),
    "saves" to L("Saves", "Arrêts"),
    "passPct" to L("Pass accuracy", "Passes réussies"),
    "accuratePasses" to L("Accurate passes", "Passes réussies"),
    "totalPasses" to L("Passes", "Passes"),
    "fieldGoalsMade-fieldGoalsAttempted" to L("Field goals", "Tirs réussis"),
    "fieldGoalPct" to L("Field goal %", "Réussite aux tirs (%)"),
    "threePointFieldGoalsMade-threePointFieldGoalsAttempted" to L("Three-pointers", "Tirs à 3 points"),
    "threePointFieldGoalPct" to L("Three-point %", "Réussite à 3 points (%)"),
    "freeThrowsMade-freeThrowsAttempted" to L("Free throws", "Lancers francs"),
    "freeThrowPct" to L("Free throw %", "Réussite aux lancers (%)"),
    "totalRebounds" to L("Rebounds", "Rebonds"),
    "offensiveRebounds" to L("Offensive rebounds", "Rebonds offensifs"),
    "defensiveRebounds" to L("Defensive rebounds", "Rebonds défensifs"),
    "assists" to L("Assists", "Passes décisives"),
    "steals" to L("Steals", "Interceptions"),
    "blocks" to L("Blocks", "Contres"),
    "turnovers" to L("Turnovers", "Balles perdues"),
)

/** A provider's backup feeds ("BEIN 5 [BK]", "[BK1]") are the same channel: only the best ranked is proposed. */
internal fun mainFeed(name: String): String = name.replace(Regex("""(?i)\s*[\[(]\s*BK\d*\s*[\])]"""), "").trim().uppercase()

private const val MAX_CHANNELS = 6
private const val MAX_STATS = 8
