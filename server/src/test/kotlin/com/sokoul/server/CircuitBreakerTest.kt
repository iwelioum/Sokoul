package com.sokoul.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CircuitBreakerTest {
    private var now = 0L
    private val breaker = CircuitBreaker({ now }, threshold = 3, openMillis = 60_000L)

    @Test fun `three failures in a row pause a site, then one try decides`() {
        repeat(2) { breaker.failure("Coflix") }
        assertTrue(breaker.allow("Coflix"))
        breaker.failure("Coflix")
        assertFalse(breaker.allow("Coflix"))
        assertTrue(breaker.paused("Coflix"))
        assertTrue(breaker.allow("FStream"))

        now += 60_000L
        assertTrue(breaker.allow("Coflix"))
        // Half-open: only one caller tries at a time.
        assertFalse(breaker.allow("Coflix"))
        breaker.failure("Coflix")
        assertFalse(breaker.allow("Coflix"))

        now += 60_000L
        assertTrue(breaker.allow("Coflix"))
        breaker.success("Coflix")
        assertTrue(breaker.allow("Coflix"))
        assertFalse(breaker.paused("Coflix"))
    }

    @Test fun `a success resets the count`() {
        repeat(2) { breaker.failure("Coflix") }
        breaker.success("Coflix")
        repeat(2) { breaker.failure("Coflix") }
        assertTrue(breaker.allow("Coflix"))
    }
}
