package com.sokoul.iptv.data.net

import com.sokoul.iptv.data.sport.EventStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScoreboardEventsTest {
    private fun board(state: String, name: String) = """{"events":[{"id":"7","date":"2026-11-28T14:00Z","competitions":[{
        "status":{"displayClock":"45'","type":{"state":"$state","name":"$name","completed":false}},
        "competitors":[
          {"homeAway":"home","score":"1","team":{"id":"1","abbreviation":"RCL","shortDisplayName":"Lens","color":"ffcc00"}},
          {"homeAway":"away","score":"0","team":{"id":"2","abbreviation":"LIL","shortDisplayName":"Lille"}}]}]}]}"""

    @Test fun the_scoreboard_is_read_in_the_sports_model_with_its_provenance() {
        val e = SportScoresParse.events(board("in", "STATUS_HALFTIME"), SportLeague.Ligue1, 42L).single()
        assertEquals(EventStatus.HalfTime, e.status)
        assertEquals("ESPN", e.provenance.provider)
        assertEquals(42L, e.provenance.fetchedAt)
        assertEquals(0xFFFFCC00L, e.home.color)
        assertNull(e.away.color)
    }

    @Test fun the_page_reads_the_same_match_as_a_view() {
        val m = SportScoresParse.matches(board("in", "STATUS_HALFTIME"), SportLeague.Ligue1).single()
        assertEquals(MatchState.Live, m.state)
        assertEquals("Lens – Lille", m.title)
        assertEquals("1", m.home.score)
        assertEquals(MatchState.Off, SportScoresParse.matches(board("post", "STATUS_POSTPONED"), SportLeague.Ligue1).single().state)
    }
}
