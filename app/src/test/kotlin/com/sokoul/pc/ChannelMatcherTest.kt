package com.sokoul.pc

import com.sokoul.desktop.data.Channel
import com.sokoul.desktop.data.Program
import com.sokoul.iptv.data.net.MatchState
import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.net.SportMatch
import com.sokoul.iptv.data.net.SportTeam
import com.sokoul.pc.live.sport.ChannelMatcher
import com.sokoul.pc.live.sport.ManualChannelChoice
import com.sokoul.pc.live.sport.MatchConfidence
import com.sokoul.pc.live.sport.MatchReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelMatcherTest {
    private val kickoff = 1_764_000_000_000L
    private val match = SportMatch("1", SportLeague.Ligue1, kickoff, MatchState.Upcoming, null, null,
        SportTeam("OLM", "Marseille", null, null, null), SportTeam("MNS", "Le Mans", null, null, null), listOf("beIN Sports"))

    private fun channel(id: String, name: String) = Channel(1, id, 1, name, null, "c", null, id, null, null, null, 0)
    private fun program(title: String, start: Long = kickoff - 15 * 60_000L) = Program("k", start, start + 2 * 3_600_000L, title, null)

    @Test fun both_clubs_in_the_guide_during_the_match_is_likely() {
        val ranked = ChannelMatcher.rank(match, listOf(
            channel("bein1", "FR| beIN SPORTS 1 HD") to program("Football : Marseille / Le Mans"),
            channel("canal", "FR| CANAL+ SPORT") to program("Le Mans - Marseille"),
        ))
        assertEquals("bein1", ranked.first().channel.id)
        assertEquals(MatchConfidence.Likely, ranked.first().confidence)
        assertTrue(MatchReason.BothClubsInGuide in ranked.first().reasons)
        assertEquals(MatchConfidence.Likely, ranked[1].confidence)
    }

    @Test fun the_usual_broadcaster_alone_is_only_possible() {
        val ranked = ChannelMatcher.rank(match, listOf(channel("bein2", "FR| beIN SPORTS 2") to program("Football")))
        assertEquals(MatchConfidence.Possible, ranked.single().confidence)
        assertTrue(ranked.single().score < ChannelMatcher.LIKELY)
    }

    @Test fun the_right_names_at_the_wrong_time_fall_away() {
        val replay = program("Marseille / Le Mans", start = kickoff + 26 * 3_600_000L)
        val ranked = ChannelMatcher.rank(match, listOf(channel("x", "FR| L'EQUIPE") to replay))
        assertTrue(ranked.isEmpty() || ranked.single().confidence == MatchConfidence.Possible)
    }

    @Test fun nothing_in_common_is_not_proposed() {
        assertTrue(ChannelMatcher.rank(match, listOf(channel("tf1", "FR| TF1") to program("Journal"))).isEmpty())
    }

    @Test fun the_owners_choice_comes_first_and_is_kept_per_profile() {
        val store = HashMap<String, String?>()
        val choices = ManualChannelChoice({ store[it] }, { k, v -> store[k] = v })
        choices.choose("p1", match, "tf1")
        val chosen = choices.chosen("p1", match)
        assertEquals(null, choices.chosen("p2", match))
        val ranked = ChannelMatcher.rank(match, listOf(
            channel("bein1", "FR| beIN SPORTS 1") to program("Marseille / Le Mans"),
            channel("tf1", "FR| TF1") to null,
        ), chosen)
        assertEquals("tf1", ranked.first().channel.id)
        assertEquals(MatchConfidence.Chosen, ranked.first().confidence)
        // The same match listed under another provider's id keeps the choice.
        assertEquals(ChannelMatcher.matchKey(match), ChannelMatcher.matchKey(match.copy(id = "espn-99")))
    }
}
