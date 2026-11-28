package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpoilerPolicyTest {
    private fun event(status: EventStatus) = SportEvent("7", SportLeague.Ligue1, 0L, status,
        EventTeam("a", "Lens", null, null, "2"), EventTeam("b", "Lille", null, null, "1"), "62'", null, emptyList(), SportProvenance("ESPN", 0L, "7"))
    private val goal = KeyEvent(KeyEventKind.Goal, "12'", 1, "a", "Thauvin", null)

    @Test fun on_it_hides_the_score_events_and_result_of_a_started_match() {
        val policy = SpoilerPolicy(enabled = true)
        val shown = policy.detail(MatchDetail(event(EventStatus.Live), keyEvents = listOf(goal), headlines = listOf("Lens beat Lille")))
        assertNull(shown.event.home.score)
        assertNull(shown.event.clock)
        assertEquals(EventStatus.Live, shown.event.status)
        assertTrue(shown.keyEvents.isEmpty() && shown.headlines.isEmpty())
        assertEquals("News on Lens – Lille", policy.notification("7", true, "Goal! Lens 2–1", "News on Lens – Lille"))
    }

    @Test fun nothing_is_hidden_before_kick_off_or_when_off() {
        assertFalse(SpoilerPolicy(true).hides(event(EventStatus.Scheduled)))
        assertEquals("2", SpoilerPolicy(false).event(event(EventStatus.Finished)).home.score)
    }

    @Test fun revealing_shows_that_match_only() {
        val policy = SpoilerPolicy(true).reveal("7")
        assertEquals("2", policy.event(event(EventStatus.Finished)).home.score)
        assertTrue(policy.hides("8", started = true))
    }

    @Test fun stored_per_profile() {
        assertEquals("sport.spoiler_free.p1", SpoilerPolicy.key("p1"))
        assertTrue(SpoilerPolicy.of("1").enabled)
        assertFalse(SpoilerPolicy.of(null).enabled)
    }
}
