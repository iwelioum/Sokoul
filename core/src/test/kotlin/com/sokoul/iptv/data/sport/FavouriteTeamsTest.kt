package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.MatchState
import com.sokoul.iptv.data.net.SportKind
import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.net.SportMatch
import com.sokoul.iptv.data.net.SportTeam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavouriteTeamsTest {
    private fun team(name: String) = SportTeam(name.take(3), name, null, null, null)
    private fun match(id: String, home: String, start: Long, state: MatchState, league: SportLeague = SportLeague.Ligue1) =
        SportMatch(id, league, start, state, null, null, team(home), team("Other"), emptyList())

    @Test fun live_first_then_next_then_latest_results_across_competitions() {
        val mine = FavouriteTeams().toggled(SportKind.Football, "Lens")
        val all = listOf(
            match("old", "Lens", 1, MatchState.Finished), match("next", "Lens", 50, MatchState.Upcoming, SportLeague.CoupeDeFrance),
            match("recent", "Lens", 20, MatchState.Finished), match("live", "Lens", 30, MatchState.Live), match("other", "Lille", 5, MatchState.Live),
        )
        assertEquals(listOf("live", "next", "recent", "old"), mine.matches(all).map { it.id })
    }

    @Test fun the_same_name_in_another_sport_is_another_team() {
        val mine = FavouriteTeams().toggled(SportKind.Football, "Union")
        assertTrue(mine.matches(listOf(match("r", "Union", 1, MatchState.Upcoming, SportLeague.Top14))).isEmpty())
    }

    @Test fun kept_and_read_back_then_removed() {
        val mine = FavouriteTeams().toggled(SportKind.Football, "Lens").toggled(SportKind.Basketball, "Lakers")
        assertEquals(mine, FavouriteTeams.of(mine.encode()))
        assertEquals(setOf("Basketball:Lakers"), mine.toggled(SportKind.Football, "Lens").keys)
        assertTrue(FavouriteTeams.of(null).keys.isEmpty())
    }
}
