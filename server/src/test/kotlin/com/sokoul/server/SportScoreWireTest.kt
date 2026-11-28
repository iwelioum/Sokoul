package com.sokoul.server

import com.sokoul.iptv.data.net.MatchState
import com.sokoul.iptv.data.net.SportDataFreshness
import com.sokoul.iptv.data.net.SportEvent
import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.net.SportProvenance
import com.sokoul.iptv.data.net.SportTeam
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SportScoreWireTest {
    @Test
    fun web_score_keeps_event_provenance_in_the_server_response() {
        val source = SportProvenance("espn", "event-42", 1_800_000_000_000L, SportDataFreshness.Unknown)
        val event = SportEvent(
            id = "event-42",
            league = SportLeague.Ligue1,
            start = 1_800_000_000_000L,
            state = MatchState.Live,
            clock = "37'",
            venue = null,
            home = SportTeam("HOM", "Home FC", null, null, "1"),
            away = SportTeam("AWY", "Away FC", null, null, "0"),
            broadcasts = emptyList(),
            provenance = listOf(source),
        )

        val wire = event.webScore()
        assertEquals(listOf(source), wire.provenance)
        val json = Json.encodeToString(wire)
        assertTrue(json, json.contains("\"providerId\":\"espn\""))
        assertTrue(json, json.contains("\"freshness\":\"Unknown\""))
    }
}
