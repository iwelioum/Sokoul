package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EspnSummaryParserTest {
    private fun fixture(name: String) = javaClass.getResource("/sport/$name")!!.readText(Charsets.UTF_8)

    /** Marseille 2–3 Le Mans, Ligue 1, 2026-11-22: a recorded ESPN summary, trimmed. */
    private val football by lazy { EspnSummaryParser.parse(fixture("espn-summary-football.json"), SportLeague.Ligue1, 1_000L)!! }

    @Test fun the_match_and_its_provenance() {
        val e = football.event
        assertEquals("401876400", e.id)
        assertEquals(EventStatus.Finished, e.status)
        assertEquals("Marseille", e.home.name)
        assertEquals("Le Mans", e.away.name)
        assertEquals("2", e.home.score)
        assertEquals("3", e.away.score)
        assertNull("no clock once finished", e.clock)
        assertEquals(listOf("beIN Sports"), e.broadcasts)
        assertEquals(SportProvenance("ESPN", 1_000L, "401876400"), e.provenance)
        assertTrue(e.venue!!.startsWith("Stade V"))
    }

    @Test fun key_events_keep_only_what_happened_with_its_minute() {
        val goals = football.keyEvents.filter { it.kind == KeyEventKind.Goal }
        assertEquals("Amine Gouiri", goals.first().player)
        assertEquals("33'", goals.first().minute)
        assertEquals("176", goals.first().teamId)
        val sub = football.keyEvents.first { it.kind == KeyEventKind.Substitution }
        assertEquals("Jean Vercruysse", sub.player)
        assertEquals("Antoine Rabillard", sub.other)
        assertTrue(football.keyEvents.any { it.kind == KeyEventKind.YellowCard })
        // Kick-off and half-time are the status's to say, not events.
        assertTrue(football.keyEvents.none { it.kind == KeyEventKind.Other })
    }

    @Test fun lineups_stats_history_and_table() {
        val om = football.lineups.first()
        assertEquals("4-2-3-1", om.formation)
        assertEquals("Jeffrey de Lange", om.starters.first().name)
        assertEquals(1, om.bench.size)
        val possession = football.stats.first { it.key == "possessionPct" }
        assertEquals("55.2" to "44.8", possession.home to possession.away)
        assertEquals(2, football.headToHead.size)
        assertEquals("Marseille", football.headToHead.first().home)
        assertEquals(listOf("L", "W"), football.form.getValue("176").map { it.result })
        val psg = football.standings.first()
        assertEquals(1, psg.rank)
        assertEquals(26, psg.points)
        assertEquals("+13", psg.goalDifference)
        assertEquals(2, football.headlines.size)
    }

    @Test fun a_match_not_yet_played_says_no_score_and_a_live_one_its_clock() {
        val scheduled = EspnSummaryParser.parse(summary("pre", "STATUS_SCHEDULED", score = "0"), SportLeague.Ligue1, 0L)!!
        assertEquals(EventStatus.Scheduled, scheduled.event.status)
        assertNull("ESPN's 0 before kick-off is not a score", scheduled.event.home.score)
        val live = EspnSummaryParser.parse(summary("in", "STATUS_FIRST_HALF", score = "1", clock = "27'"), SportLeague.Ligue1, 0L)!!
        assertEquals(EventStatus.Live, live.event.status)
        assertEquals("27'", live.event.clock)
        assertEquals("1", live.event.home.score)
        assertEquals(EventStatus.HalfTime, EspnSummaryParser.parse(summary("in", "STATUS_HALFTIME"), null, 0L)!!.event.status)
        assertEquals(EventStatus.Postponed, EspnSummaryParser.parse(summary("post", "STATUS_POSTPONED"), null, 0L)!!.event.status)
    }

    @Test fun games_of_the_season_series_still_to_come_are_not_past_meetings() {
        fun game(date: String) = """{"date":"$date","competitors":[{"homeAway":"home","score":"0","team":{"displayName":"Bulls"}},
            {"homeAway":"away","score":"0","team":{"displayName":"Pacers"}}]}"""
        val json = """{"header":{"id":"9","competitions":[{"date":"2026-11-29T01:00Z","competitors":[
            {"homeAway":"home","team":{"id":"1","displayName":"Bulls"}},{"homeAway":"away","team":{"id":"2","displayName":"Pacers"}}]}]},
            "seasonseries":[{"events":[${game("2026-03-01T01:00Z")},${game("2026-11-29T01:00Z")},${game("2027-01-05T01:00Z")}]}]}"""
        val detail = EspnSummaryParser.parse(json, SportLeague.entries.first(), 0L)!!
        assertEquals(1, detail.headToHead.size)
    }

    @Test fun basketball_has_no_key_events_but_its_box_score() {
        val nba = EspnSummaryParser.parse(fixture("espn-summary-basketball.json"), SportLeague.Nba, 0L)!!
        assertEquals("Lakers", nba.event.home.name)
        assertEquals("112", nba.event.home.score)
        assertTrue(nba.keyEvents.isEmpty())
        assertEquals("48.9", nba.stats.first { it.key == "fieldGoalPct" }.home)
        assertTrue("nothing invented", nba.lineups.isEmpty() && nba.headToHead.isEmpty())
    }

    @Test fun nonsense_gives_nothing() {
        assertNull(EspnSummaryParser.parse("not json", null, 0L))
        assertNull(EspnSummaryParser.parse("{}", null, 0L))
        assertNotNull(EspnSummaryParser.parse(summary("pre", "STATUS_SCHEDULED"), null, 0L))
    }

    private fun summary(state: String, name: String, score: String? = null, clock: String? = null) = """
        {"header":{"id":"9","competitions":[{"date":"2026-11-28T20:00Z","status":{"displayClock":${clock?.let { "\"$it\"" } ?: "null"},
        "type":{"state":"$state","name":"$name","completed":${state == "post"}}},"competitors":[
        {"homeAway":"home","score":${score?.let { "\"$it\"" } ?: "null"},"team":{"id":"1","shortDisplayName":"Lens"}},
        {"homeAway":"away","score":${score?.let { "\"$it\"" } ?: "null"},"team":{"id":"2","shortDisplayName":"Lille"}}]}]}}
    """.trimIndent()
}
