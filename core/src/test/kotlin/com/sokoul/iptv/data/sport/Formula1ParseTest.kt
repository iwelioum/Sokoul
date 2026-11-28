package com.sokoul.iptv.data.sport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shape of ESPN's racing/f1 scoreboard read on 2026-11-28 (Qatar), trimmed. */
class Formula1ParseTest {
    private val body = """{"events":[{"id":"600057450","name":"Qatar Airways Qatar Grand Prix",
      "circuit":{"fullName":"Lusail International Circuit","address":{"city":"Lusail","country":"Qatar"}},
      "competitions":[
        {"id":"5","date":"2026-11-29T16:00Z","type":{"abbreviation":"Race"},"status":{"type":{"state":"pre"}},
         "competitors":[{"order":1,"athlete":{"displayName":"Nobody Yet"}}]},
        {"id":"1","date":"2026-11-27T13:30Z","type":{"abbreviation":"FP1"},"status":{"type":{"state":"post","completed":true}},
         "competitors":[
           {"order":2,"athlete":{"displayName":"Second Driver"}},
           {"order":1,"athlete":{"displayName":"Kimi Antonelli","flag":{"href":"https://a.espncdn.com/i/teamlogos/countries/500/ita.png"}}}]}]}]}"""

    @Test fun the_weekend_its_sessions_in_order_and_who_leads() {
        val w = Formula1Parse.weekends(body, 9L).single()
        assertEquals("Lusail, Qatar", w.place)
        assertEquals("ESPN", w.provenance.provider)
        assertEquals(listOf(F1SessionKind.Practice1, F1SessionKind.Race), w.sessions.map { it.kind })
        assertEquals("Kimi Antonelli", w.sessions.first().classification.first().driver)
        assertEquals(EventStatus.Finished, w.sessions.first().status)
    }

    @Test fun a_session_not_run_has_no_order_even_if_the_provider_lists_names() {
        val race = Formula1Parse.weekends(body, 0L).single().sessions.last()
        assertEquals(EventStatus.Scheduled, race.status)
        assertTrue(race.classification.isEmpty())
    }

    @Test fun an_unreadable_answer_gives_nothing() {
        assertTrue(Formula1Parse.weekends("<html>", 0L).isEmpty())
        assertTrue(Formula1Parse.weekends("""{"events":[{"id":"1","name":"x","competitions":[]}]}""", 0L).isEmpty())
    }
}
