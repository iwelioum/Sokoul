package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A source of match details: ESPN today; football-data.org, API-Football or TheSportsDB through the Sokoul server later. */
interface SportDetailProvider {
    /** Shown as provenance and in the engine's state; never a URL or a key. */
    val name: String
    /** Calls allowed per day by the provider's plan; null when there is no stated quota. */
    val dailyQuota: Int? get() = null
    /** The match's detail; null when the provider does not know it. Throws when it could not be asked. */
    suspend fun detail(league: SportLeague, eventId: String): MatchDetail?
}

/** What the engine gives back: the detail, whether it is older than its freshness, and who gave it. */
data class Sourced<T>(val value: T, val provider: String, val fetchedAt: Long, val stale: Boolean)

/**
 * Opens after [threshold] failures in a row: the provider is left alone for [coolMs], then one call is tried
 * (half-open); its success closes the breaker, its failure opens it again.
 */
class CircuitBreaker(private val threshold: Int = 3, private val coolMs: Long = 60_000L) {
    enum class State { Closed, Open, HalfOpen }
    private var failures = 0
    private var openedAt: Long? = null

    fun state(now: Long): State = when (val at = openedAt) {
        null -> State.Closed
        else -> if (now - at >= coolMs) State.HalfOpen else State.Open
    }
    fun allows(now: Long) = state(now) != State.Open
    fun success() { failures = 0; openedAt = null }
    fun failure(now: Long) {
        failures++
        if (openedAt != null || failures >= threshold) openedAt = now
    }
}

/** Calls counted per UTC day against a provider's daily quota. */
class DailyQuota(private val limit: Int?) {
    private var day = -1L
    private var used = 0
    fun remaining(now: Long): Int? { roll(now); return limit?.let { (it - used).coerceAtLeast(0) } }
    fun take(now: Long): Boolean {
        roll(now)
        if (limit != null && used >= limit) return false
        used++
        return true
    }
    private fun roll(now: Long) { val d = now / DAY_MS; if (d != day) { day = d; used = 0 } }
    private companion object { const val DAY_MS = 86_400_000L }
}

/**
 * Asks the providers in order, with a cache whose freshness follows the match (live 20 s, before kick-off 10 min,
 * finished 24 h), a daily quota and a circuit breaker per provider. When every provider fails, the last known detail
 * is given back marked stale rather than nothing. The clock is injected for tests.
 */
class SportProviderEngine(
    private val providers: List<SportDetailProvider>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val sourced: Sourced<MatchDetail>)
    private val cache = HashMap<String, Entry>()
    private val breakers = providers.associate { it.name to CircuitBreaker() }
    private val quotas = providers.associate { it.name to DailyQuota(it.dailyQuota) }
    private val lock = Mutex()

    fun breaker(provider: String): CircuitBreaker.State? = breakers[provider]?.state(clock())
    fun remaining(provider: String): Int? = quotas[provider]?.remaining(clock())

    suspend fun detail(league: SportLeague, eventId: String, force: Boolean = false): Sourced<MatchDetail>? {
        val key = "${league.name}:$eventId"
        val now = clock()
        val kept = lock.withLock { cache[key] }
        if (!force && kept != null && now - kept.sourced.fetchedAt < ttl(kept.sourced.value.event.status)) return kept.sourced
        for (p in providers) {
            val breaker = breakers.getValue(p.name)
            if (!lock.withLock { breaker.allows(now) && quotas.getValue(p.name).take(now) }) continue
            val found = try {
                p.detail(league, eventId)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                lock.withLock { breaker.failure(clock()) }
                continue
            }
            lock.withLock { breaker.success() }
            if (found != null) {
                val sourced = Sourced(found, p.name, clock(), stale = false)
                lock.withLock { cache[key] = Entry(sourced) }
                return sourced
            }
        }
        return kept?.sourced?.copy(stale = true)
    }

    companion object {
        const val LIVE_TTL_MS = 20_000L
        const val SCHEDULED_TTL_MS = 10 * 60_000L
        const val FINISHED_TTL_MS = 24 * 3_600_000L

        fun ttl(status: EventStatus): Long = when (status) {
            EventStatus.Live, EventStatus.HalfTime -> LIVE_TTL_MS
            EventStatus.Scheduled -> SCHEDULED_TTL_MS
            EventStatus.Finished, EventStatus.Postponed -> FINISHED_TTL_MS
        }
    }
}
