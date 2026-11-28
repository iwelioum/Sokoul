package com.sokoul.iptv.data.sport

/**
 * Spoiler-free mode, per profile: while on, a started match shows no score, no key event, no result, in rows, in the
 * Match Center and in notifications, until the viewer reveals that match by an explicit action. Immutable: [reveal]
 * gives a new policy.
 */
data class SpoilerPolicy(val enabled: Boolean, val revealed: Set<String> = emptySet()) {
    /** Whether what happened in [eventId] is to be hidden. Nothing is hidden before kick-off: there is nothing to spoil. */
    fun hides(eventId: String, started: Boolean): Boolean = enabled && started && eventId !in revealed
    fun hides(e: SportEvent): Boolean = hides(e.id, e.status.started)

    fun reveal(eventId: String) = copy(revealed = revealed + eventId)

    /** The event as it may be shown: scores and clock removed when hidden (the status stays: "live", "finished"). */
    fun event(e: SportEvent): SportEvent = if (!hides(e)) e else e.copy(home = e.home.copy(score = null), away = e.away.copy(score = null), clock = null)

    /** The detail as it may be shown: no events, stats, lineups' changes or headlines while hidden. */
    fun detail(d: MatchDetail): MatchDetail = if (!hides(d.event)) d else d.copy(
        event = event(d.event),
        keyEvents = emptyList(),
        stats = emptyList(),
        // Today's headlines name the result; the standings already count it.
        headlines = emptyList(),
        standings = emptyList(),
    )

    /** A notification's text: the [spoiling] one, else a neutral one that only says the match has news. */
    fun notification(eventId: String, started: Boolean, spoiling: String, neutral: String): String =
        if (hides(eventId, started)) neutral else spoiling

    companion object {
        /** The stored form: "1" on, anything else off; one setting per profile, read by the app. */
        fun key(profileId: String) = "sport.spoiler_free.$profileId"
        fun of(stored: String?) = SpoilerPolicy(stored == "1")
    }
}
