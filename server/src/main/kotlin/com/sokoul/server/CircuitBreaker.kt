package com.sokoul.server

/**
 * Pauses a failing outside service (Phase 3). After [threshold] failures in a row the breaker opens: [allow] says no
 * for [openMillis], so a dead site stops costing every search its whole timeout. Then one try goes through
 * (half-open): a success closes it, a failure opens it again for the same time.
 */
class CircuitBreaker(
    private val nowMillis: () -> Long,
    private val threshold: Int = 3,
    private val openMillis: Long = 5 * 60_000L,
) {
    private class State(var failures: Int = 0, var openUntil: Long = 0, var trying: Boolean = false)

    private val states = HashMap<String, State>()

    /** True when [name] may be asked now. In the half-open state only one caller gets true. */
    fun allow(name: String): Boolean = synchronized(states) {
        val s = states[name] ?: return true
        if (s.failures < threshold) return true
        if (nowMillis() < s.openUntil || s.trying) return false
        s.trying = true
        true
    }

    fun success(name: String) {
        synchronized(states) { states.remove(name) }
    }

    fun failure(name: String): Unit = synchronized(states) {
        val s = states.getOrPut(name) { State() }
        s.failures++
        s.trying = false
        if (s.failures >= threshold) s.openUntil = nowMillis() + openMillis
    }

    /** The names paused now (for the owner's health page). */
    fun pausedNames(): List<String> = synchronized(states) {
        states.filter { (_, s) -> s.failures >= threshold && nowMillis() < s.openUntil }.keys.toList()
    }

    /** True while [name] is paused (for a status line). */
    fun paused(name: String): Boolean = synchronized(states) {
        val s = states[name] ?: return false
        s.failures >= threshold && nowMillis() < s.openUntil
    }
}
