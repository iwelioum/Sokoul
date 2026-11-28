package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportProviderEngineTest {
    private var now = 1_000_000L
    private val clock = { now }

    private fun detail(status: EventStatus, provider: String = "fake") = MatchDetail(
        SportEvent("1", SportLeague.Ligue1, 0L, status, EventTeam("a", "Lens", "RCL", null), EventTeam("b", "Lille", "LIL", null),
            null, null, emptyList(), SportProvenance(provider, now, "1")),
    )

    private class Fake(override val name: String, override val dailyQuota: Int? = null, var answer: () -> MatchDetail?) : SportDetailProvider {
        var calls = 0
        override suspend fun detail(league: SportLeague, eventId: String): MatchDetail? { calls++; return answer() }
    }

    @Test fun freshness_follows_the_match() = runBlocking {
        var status = EventStatus.Live
        val p = Fake("fake") { detail(status) }
        val engine = SportProviderEngine(listOf(p), clock)
        engine.detail(SportLeague.Ligue1, "1")
        now += 19_000; engine.detail(SportLeague.Ligue1, "1")
        assertEquals("live: kept 20 s", 1, p.calls)
        now += 2_000; status = EventStatus.Finished; engine.detail(SportLeague.Ligue1, "1")
        assertEquals(2, p.calls)
        now += 23 * 3_600_000L; engine.detail(SportLeague.Ligue1, "1")
        assertEquals("finished: kept 24 h", 2, p.calls)
        assertEquals(10 * 60_000L, SportProviderEngine.ttl(EventStatus.Scheduled))
    }

    @Test fun the_breaker_opens_after_three_failures_and_half_opens_after_a_minute() = runBlocking {
        val broken = Fake("broken") { throw java.io.IOException("down") }
        val backup = Fake("backup") { detail(EventStatus.Scheduled, "backup") }
        val engine = SportProviderEngine(listOf(broken, backup), clock)
        repeat(3) { engine.detail(SportLeague.Ligue1, "1", force = true) }
        assertEquals(CircuitBreaker.State.Open, engine.breaker("broken"))
        engine.detail(SportLeague.Ligue1, "1", force = true)
        assertEquals("not asked while open", 3, broken.calls)
        assertEquals("backup", engine.detail(SportLeague.Ligue1, "1", force = true)!!.provider)
        now += 60_000
        assertEquals(CircuitBreaker.State.HalfOpen, engine.breaker("broken"))
        broken.answer = { detail(EventStatus.Scheduled, "broken") }
        assertEquals("broken", engine.detail(SportLeague.Ligue1, "1", force = true)!!.provider)
        assertEquals(CircuitBreaker.State.Closed, engine.breaker("broken"))
    }

    @Test fun a_spent_quota_skips_the_provider_until_the_next_day() = runBlocking {
        val limited = Fake("limited", dailyQuota = 2) { detail(EventStatus.Live) }
        val engine = SportProviderEngine(listOf(limited), clock)
        repeat(3) { engine.detail(SportLeague.Ligue1, "1", force = true) }
        assertEquals(2, limited.calls)
        assertEquals(0, engine.remaining("limited"))
        now += 86_400_000L
        engine.detail(SportLeague.Ligue1, "1", force = true)
        assertEquals(3, limited.calls)
    }

    @Test fun when_everything_fails_the_last_detail_comes_back_marked_stale() = runBlocking {
        var up = true
        val p = Fake("fake") { if (up) detail(EventStatus.Live) else throw java.io.IOException("down") }
        val engine = SportProviderEngine(listOf(p), clock)
        assertFalse(engine.detail(SportLeague.Ligue1, "1")!!.stale)
        up = false; now += 30_000
        assertTrue(engine.detail(SportLeague.Ligue1, "1")!!.stale)
        assertNull("nothing known, nothing invented", engine.detail(SportLeague.Ligue1, "2"))
    }
}
