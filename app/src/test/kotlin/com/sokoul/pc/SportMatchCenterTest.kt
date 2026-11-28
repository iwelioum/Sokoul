package com.sokoul.pc

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.sokoul.pc.live.sport.MatchCenterOverview
import com.sokoul.pc.live.sport.MatchCenterBackBoundary
import com.sokoul.pc.live.sport.MatchCenterPhase
import com.sokoul.pc.live.sport.MatchState
import com.sokoul.pc.live.sport.SportLeague
import com.sokoul.pc.live.sport.SportEvent
import com.sokoul.pc.live.sport.SportDataFreshness
import com.sokoul.pc.live.sport.SportProvenance
import com.sokoul.pc.live.sport.SportTeam
import com.sokoul.pc.live.sport.matchCenterPhase
import com.sokoul.pc.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class SportMatchCenterTest {
    @Test
    fun escape_closes_an_empty_match_center_without_leaving_sport() = runComposeUiTest {
        setContent {
            val opened = remember { mutableStateOf(true) }
            if (opened.value) MatchCenterBackBoundary(onClose = { opened.value = false }) {}
        }
        waitForIdle()

        onNodeWithTag("sports-match-center").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag("sports-match-center").assertDoesNotExist()
    }

    @Test
    fun match_states_map_to_distinct_center_phases() {
        assertEquals(MatchCenterPhase.Upcoming, matchCenterPhase(match(MatchState.Upcoming)))
        assertEquals(MatchCenterPhase.Live, matchCenterPhase(match(MatchState.Live)))
        assertEquals(MatchCenterPhase.Finished, matchCenterPhase(match(MatchState.Finished)))
        assertEquals(MatchCenterPhase.Unavailable, matchCenterPhase(match(MatchState.Off)))
    }

    @Test
    fun upcoming_match_does_not_show_a_score_even_if_the_payload_contains_one() = runComposeUiTest {
        Strings.applyLanguage("en")
        setContent { MatchCenterOverview(match(MatchState.Upcoming, "4", "2")) }

        onNodeWithTag("sport-match-center-overview").assertExists()
        onNodeWithText("Upcoming").assertExists()
        onNodeWithText("4 – 2").assertDoesNotExist()
        onNodeWithText("Detailed events, line-ups and statistics are not available from this score feed.").assertExists()
    }

    @Test
    fun event_provenance_and_unverified_freshness_are_visible_in_the_match_center() = runComposeUiTest {
        Strings.applyLanguage("en")
        val event = match(MatchState.Upcoming).copy(
            provenance = listOf(SportProvenance("espn", "fixture-1", 1_800_000_000_000, SportDataFreshness.Unknown)),
        )
        setContent { MatchCenterOverview(event) }

        onNodeWithTag("sport-match-center-overview").assertExists()
        onNodeWithText("ESPN · Retrieved at", substring = true).assertExists()
        onNodeWithText("Freshness not verified").assertExists()
    }

    @Test
    fun live_match_shows_its_score_and_clock() = runComposeUiTest {
        Strings.applyLanguage("en")
        setContent { MatchCenterOverview(match(MatchState.Live, "1", "0", "37'")) }
        onNodeWithText("1 – 0").assertExists()
        onNodeWithText("LIVE · 37'").assertExists()
    }

    @Test
    fun finished_match_shows_its_final_score() = runComposeUiTest {
        Strings.applyLanguage("en")
        setContent { MatchCenterOverview(match(MatchState.Finished, "2", "1")) }
        onNodeWithText("2 – 1").assertExists()
        onNodeWithText("Full time").assertExists()
    }

    @Test
    fun unknown_status_is_not_claimed_to_be_postponed() = runComposeUiTest {
        Strings.applyLanguage("en")
        setContent { MatchCenterOverview(match(MatchState.Off)) }

        onNodeWithText("Match status unavailable").assertExists()
        onNodeWithText("Postponed").assertDoesNotExist()
    }

    private fun match(state: MatchState, homeScore: String? = null, awayScore: String? = null, clock: String? = null) =
        SportEvent(
            id = "fixture-1",
            league = SportLeague.Ligue1,
            start = 1_800_000_000_000,
            state = state,
            clock = clock,
            venue = "Sokoul Stadium",
            home = SportTeam("HOM", "Home FC", null, null, homeScore),
            away = SportTeam("AWY", "Away FC", null, null, awayScore),
            broadcasts = emptyList(),
        )
}
