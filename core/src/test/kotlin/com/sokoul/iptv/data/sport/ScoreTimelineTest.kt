package com.sokoul.iptv.data.sport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScoreTimelineTest {
    private fun line(score: String) = ScoreLine("LEN", "LIL", score, null, EventStatus.Live)

    @Test fun a_goal_shows_only_once_the_delay_has_passed() {
        val t = ScoreTimeline()
        t.add(line("0 – 0"), 0)
        t.add(line("1 – 0"), 20_000)
        assertEquals("0 – 0", t.shown(40_000, 30_000)?.score)
        assertEquals("1 – 0", t.shown(50_000, 30_000)?.score)
        assertEquals("1 – 0", t.shown(20_000, 0)?.score)
    }

    @Test fun nothing_is_shown_before_something_old_enough_exists() {
        val t = ScoreTimeline().apply { add(line("2 – 1"), 100_000) }
        assertNull(t.shown(110_000, 30_000))
    }

    @Test fun old_entries_go_but_the_one_still_shown_stays() {
        val t = ScoreTimeline(keepMs = 60_000)
        t.add(line("0 – 0"), 0)
        t.add(line("1 – 0"), 10_000)
        t.add(line("2 – 0"), 100_000)
        assertEquals("1 – 0", t.shown(100_000, 60_000)?.score)
    }

    @Test fun the_delay_choice_cycles_and_defaults_to_thirty_seconds() {
        assertEquals(30, ScoreTimeline.delay(null))
        assertEquals(30, ScoreTimeline.delay("7"))
        assertEquals(45, ScoreTimeline.next(30))
        assertEquals(0, ScoreTimeline.next(120))
    }
}
