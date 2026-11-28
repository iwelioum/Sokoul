package com.sokoul.pc

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import com.sokoul.iptv.data.net.MatchState
import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.net.SportMatch
import com.sokoul.iptv.data.net.SportTeam
import com.sokoul.iptv.data.sport.SpoilerPolicy
import com.sokoul.iptv.data.sport.SportProviderEngine
import com.sokoul.pc.live.sport.MatchCenterScreen
import org.junit.Test

class MatchCenterFocusTest {
    @OptIn(ExperimentalTestApi::class)
    @Test fun held_upright_the_panel_sits_under_the_match_instead_of_over_it() = runComposeUiTest {
        val match = SportMatch(
            "1", SportLeague.entries.first(), start = 0L, state = MatchState.Upcoming, clock = null, venue = null,
            home = SportTeam("HOM", "Home", null, null, null), away = SportTeam("AWA", "Away", null, null, null),
            broadcasts = emptyList(),
        )
        setContent {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(420.dp, 760.dp)) {
                MatchCenterScreen(match, SportProviderEngine(emptyList()), SpoilerPolicy(false), emptyList(), null, {}, {}, {}, {}, {}, {})
            }
        }
        waitForIdle()
        val button = onNodeWithTag("match-center-where").fetchSemanticsNode().boundsInRoot
        val panel = onNodeWithTag("match-center-panel").fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("panel $panel over button $button", panel.top >= button.bottom)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun it_opens_with_the_focus_on_where_to_watch() = runComposeUiTest {
        val match = SportMatch(
            "1", SportLeague.entries.first(), start = 0L, state = MatchState.Upcoming, clock = null, venue = null,
            home = SportTeam("HOM", "Home", null, null, null), away = SportTeam("AWA", "Away", null, null, null),
            broadcasts = emptyList(),
        )
        setContent {
            MatchCenterScreen(match, SportProviderEngine(emptyList()), SpoilerPolicy(false), emptyList(), null,
                {}, {}, {}, {}, {}, {})
        }
        waitForIdle()
        onNodeWithTag("match-center-where").assertIsFocused()
    }
}
