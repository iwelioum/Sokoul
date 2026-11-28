package com.sokoul.iptv.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowedLeaguesTest {
    private val defaults = SportLeague.followed(null)

    @Test fun nothing_chosen_follows_the_defaults_only() {
        assertTrue(SportLeague.Ligue1 in defaults && SportLeague.Nba in defaults)
        assertTrue(SportLeague.Top14 !in defaults && SportLeague.Ligue2 !in defaults)
        assertEquals(defaults, SportLeague.followed(""))
        assertEquals(defaults, SportLeague.followed("Gone,Unknown"))
    }

    @Test fun a_stored_choice_is_read_in_the_pages_order() {
        assertEquals(listOf(SportLeague.Ligue1, SportLeague.Top14), SportLeague.followed("Top14, Ligue1"))
    }

    @Test fun a_competition_is_added_and_removed_but_never_the_last_one() {
        val one = listOf(SportLeague.Ligue1)
        val two = SportLeague.toggled(one, SportLeague.Top14)
        assertEquals(listOf(SportLeague.Ligue1, SportLeague.Top14), two)
        assertEquals(one, SportLeague.toggled(two, SportLeague.Top14))
        assertEquals(one, SportLeague.toggled(one, SportLeague.Ligue1))
    }

    @Test fun no_channel_is_claimed_for_a_competition_without_a_checked_one() {
        SportLeague.entries.filterNot { it.byDefault }.forEach { assertTrue(it.name, it.frenchChannels.isEmpty()) }
    }
}
