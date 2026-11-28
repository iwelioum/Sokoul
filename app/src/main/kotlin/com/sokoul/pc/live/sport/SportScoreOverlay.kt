package com.sokoul.pc.live.sport

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sokoul.iptv.data.sport.EspnSummaryProvider
import com.sokoul.iptv.data.sport.EventStatus
import com.sokoul.iptv.data.sport.MatchDetail
import com.sokoul.iptv.data.sport.ScoreLine
import com.sokoul.iptv.data.sport.ScoreTimeline
import com.sokoul.iptv.data.sport.SpoilerPolicy
import com.sokoul.iptv.data.sport.SportProviderEngine
import com.sokoul.pc.AppDeps
import com.sokoul.pc.data.L
import com.sokoul.pc.theme.Type
import com.sokoul.pc.ui.Label
import kotlinx.coroutines.delay

/** The match the viewer opened a channel for, from its Match Center: the only time a score bar knows what is on. */
object SportOnScreen {
    data class Followed(val match: SportMatch, val channelId: String)

    var followed by mutableStateOf<Followed?>(null)

    const val DELAY_SETTING = "sport.score_delay_s"
    const val BAR_SETTING = "sport.score_bar"

    /** The score bar is on unless the viewer turned it off. */
    fun barOn(stored: String?) = stored != "0"
}

internal fun scoreLine(d: MatchDetail): ScoreLine {
    val e = d.event
    val score = e.home.score?.let { h -> e.away.score?.let { a -> "$h – $a" } }
    return ScoreLine(e.home.abbr ?: e.home.name, e.away.abbr ?: e.away.name, score?.takeIf { e.status.started }, e.clock, e.status)
}

/**
 * The score and clock over the channel that shows the followed match, [ScoreTimeline] late. Never with spoiler-free
 * mode, and never over another channel.
 */
@Composable
fun BoxScope.SportScoreOverlay(deps: AppDeps) {
    val followed = SportOnScreen.followed ?: return
    if (deps.playback.live?.key != followed.channelId) return
    val profile = deps.profiles.current
    val spoilers = remember(profile.id) { SpoilerPolicy.of(deps.db.setting(SpoilerPolicy.key(profile.id))) }
    if (spoilers.enabled || !SportOnScreen.barOn(deps.db.setting(SportOnScreen.BAR_SETTING))) return
    val match = followed.match
    val engine = remember(deps) { SportProviderEngine(listOf(EspnSummaryProvider(deps.smallHttp))) }
    val timeline = remember(match.id) { ScoreTimeline() }
    val delayMs = remember(match.id) { ScoreTimeline.delay(deps.db.setting(SportOnScreen.DELAY_SETTING)) * 1_000L }
    var line by remember(match.id) { mutableStateOf<ScoreLine?>(null) }
    LaunchedEffect(match.id) {
        var asked = 0L
        while (true) {
            val now = System.currentTimeMillis()
            if (now - asked >= SportProviderEngine.LIVE_TTL_MS) {
                asked = now
                runCatching { engine.detail(match.league, match.id, force = true) }.getOrNull()
                    ?.takeUnless { it.stale }?.let { timeline.add(scoreLine(it.value), now) }
            }
            line = timeline.shown(System.currentTimeMillis(), delayMs)
            delay(1_000L)
        }
    }
    val shown = line?.takeIf { it.status != EventStatus.Scheduled && it.score != null } ?: return
    Row(
        Modifier.align(Alignment.TopEnd).padding(top = 48.dp, end = 60.dp).clip(RoundedCornerShape(50))
            .background(Color(0xCC000000)).padding(horizontal = 26.dp, vertical = 10.dp).testTag("sport-score-bar"),
        horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Label("${shown.home}  ${shown.score}  ${shown.away}", Type.Meta.copy(fontWeight = FontWeight.Bold), Color.White, maxLines = 1)
        val moment = when (shown.status) {
            EventStatus.HalfTime -> L("Half-time", "Mi-temps").text()
            EventStatus.Finished -> L("Full time", "Terminé").text()
            else -> shown.clock
        }
        moment?.let { Label(it, Type.Meta, Color(0xFFBDBDC2), maxLines = 1) }
    }
}
