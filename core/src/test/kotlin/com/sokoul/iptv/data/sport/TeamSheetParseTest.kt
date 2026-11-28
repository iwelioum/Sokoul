package com.sokoul.iptv.data.sport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shapes of ESPN's team roster and schedule read on 2026-11-28, trimmed. */
class TeamSheetParseTest {
    private fun event(id: String, date: String, completed: Boolean, score: String) = """{"id":"$id","date":"$date","competitions":[{
        "status":{"type":{"completed":$completed}},"competitors":[
        {"homeAway":"home","team":{"displayName":"Real Betis"},"score":{"value":1.0,"displayValue":"$score"}},
        {"homeAway":"away","team":{"displayName":"Real Sociedad"},"score":{"displayValue":"0"}}]}]}"""

    @Test fun flat_and_grouped_rosters_are_read() {
        val flat = TeamSheetParse.players("""{"athletes":[{"displayName":"Diego Conde","jersey":"13","age":28,"position":{"displayName":"Goalkeeper"}}]}""")
        assertEquals(RosterPlayer("Diego Conde", "13", "Goalkeeper", 28), flat.single())
        val grouped = TeamSheetParse.players("""{"athletes":[{"position":"forwards","items":[{"fullName":"A B"},{"fullName":"C D"}]}]}""")
        assertEquals(listOf("A B", "C D"), grouped.map { it.name })
    }

    @Test fun next_games_soonest_first_results_latest_first_without_scores_before_kickoff() {
        val body = """{"events":[${event("1", "2026-11-01T17:00Z", true, "2")},${event("2", "2026-11-21T17:00Z", true, "1")},
            ${event("4", "2026-12-12T17:00Z", false, "0")},${event("3", "2026-12-05T17:00Z", false, "0")},${event("5", "2026-10-01T17:00Z", false, "0")}]}"""
        val now = com.sokoul.iptv.data.net.SportScoresParse.parseDate("2026-11-28T10:00Z")!!
        val sheet = TeamSheetParse.sheet(emptyList(), TeamSheetParse.games(body), now, SportProvenance("ESPN", now, "244"))
        assertEquals(listOf("3", "4"), sheet.next.map { it.id })
        assertEquals(listOf("2", "1"), sheet.results.map { it.id })
        assertNull(sheet.next.first().homeScore)
        assertEquals("1", sheet.results.first().homeScore)
    }

    @Test fun nothing_readable_gives_an_empty_sheet() {
        assertTrue(TeamSheetParse.players("<html>").isEmpty())
        assertTrue(TeamSheetParse.sheet(emptyList(), TeamSheetParse.games("{}"), 0L, SportProvenance("ESPN", 0L, "1")).empty)
    }
}
