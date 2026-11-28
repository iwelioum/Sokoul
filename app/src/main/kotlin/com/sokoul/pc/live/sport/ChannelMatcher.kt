package com.sokoul.pc.live.sport

import com.sokoul.desktop.data.Channel
import com.sokoul.desktop.data.Program
import java.time.Instant
import java.time.ZoneOffset

/** How sure Sokoul is that a channel shows a match. Never "certain" unless the owner said so. */
enum class MatchConfidence { Chosen, Likely, Possible }

/** Why a channel was proposed: shown to the viewer in words, so a guess never reads as a fact. */
enum class MatchReason { ChosenByOwner, BothClubsInGuide, OneClubInGuide, UsualBroadcaster, CompetitionInGuide, DuringTheMatch, OutsideTheMatch }

data class ChannelCandidate(val channel: Channel, val program: Program?, val score: Double, val reasons: List<MatchReason>) {
    val confidence get() = when {
        MatchReason.ChosenByOwner in reasons -> MatchConfidence.Chosen
        score >= ChannelMatcher.LIKELY -> MatchConfidence.Likely
        else -> MatchConfidence.Possible
    }
}

/**
 * Which of the owner's channels shows a match, with a score from 0 to 1 and its reasons (openspec sports-center
 * "smart IPTV matching"). Builds on [SportGuideMatch]: both clubs named in a programme during the match is the strong
 * sign; one club, the league's usual broadcaster in the channel's name, or the competition's name are weaker ones. The
 * owner's own association for the match always comes first. Pure and tested.
 */
object ChannelMatcher {
    const val LIKELY = 0.6
    private const val MIN = 0.2

    fun rank(
        m: SportMatch,
        candidates: List<Pair<Channel, Program?>>,
        chosen: String? = null,
    ): List<ChannelCandidate> {
        val window = SportGuideMatch.window(m)
        val broadcasters = m.broadcasts.map(::sportKey).filter { it.length >= 3 }
        val league = sportKey(m.league.label)
        val home = SportGuideMatch.clubWords(m.home)
        val away = SportGuideMatch.clubWords(m.away)
        return candidates.map { (channel, program) ->
            if (channel.id == chosen) return@map ChannelCandidate(channel, program, 1.0, listOf(MatchReason.ChosenByOwner))
            val reasons = ArrayList<MatchReason>()
            var score = 0.0
            val title = program?.title?.let(::sportKey)?.split(' ')?.toSet().orEmpty()
            val homeNamed = home.any { it in title }
            val awayNamed = away.any { it in title }
            when {
                homeNamed && awayNamed -> { score += 0.55; reasons += MatchReason.BothClubsInGuide }
                homeNamed || awayNamed -> { score += 0.25; reasons += MatchReason.OneClubInGuide }
            }
            val name = sportKey(channel.name)
            if (broadcasters.any { name.contains(it) }) { score += 0.25; reasons += MatchReason.UsualBroadcaster }
            if (league.isNotEmpty() && program != null && sportKey(program.title).contains(league)) { score += 0.1; reasons += MatchReason.CompetitionInGuide }
            if (program != null) {
                if (program.end > window.first && program.start < window.last) { score += 0.1; reasons += MatchReason.DuringTheMatch }
                else { score *= 0.3; reasons += MatchReason.OutsideTheMatch }
            }
            ChannelCandidate(channel, program, score.coerceAtMost(0.95), reasons)
        }
            .filter { it.confidence == MatchConfidence.Chosen || it.score >= MIN }
            .sortedWith(compareByDescending<ChannelCandidate> { it.confidence == MatchConfidence.Chosen }.thenByDescending { it.score })
            .distinctBy { it.channel.id }
    }

    /**
     * The key the owner's association is kept under: league, clubs and day, not a provider's id, so it holds whichever
     * provider listed the match.
     */
    fun matchKey(m: SportMatch): String {
        val day = Instant.ofEpochMilli(m.start).atZone(ZoneOffset.UTC).toLocalDate()
        return "${m.league.name}:${sportKey(m.home.abbr).replace(' ', '_')}:${sportKey(m.away.abbr).replace(' ', '_')}:$day"
    }
}

/** The owner's "this match is on this channel", per profile; read and written through the app's settings. */
class ManualChannelChoice(private val read: (String) -> String?, private val write: (String, String?) -> Unit) {
    private fun key(profileId: String, m: SportMatch) = "sport.channel.$profileId.${ChannelMatcher.matchKey(m)}"
    fun chosen(profileId: String, m: SportMatch): String? = read(key(profileId, m))
    fun choose(profileId: String, m: SportMatch, channelId: String?) = write(key(profileId, m), channelId)
}
