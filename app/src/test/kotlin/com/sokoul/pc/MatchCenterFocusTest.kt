package com.sokoul.pc

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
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
