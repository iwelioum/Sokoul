package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportKind
import com.sokoul.iptv.data.net.SportMatch

/**
 * The teams a profile follows (sports-center 6.1). A club is the same in its league and in a cup, so it is kept by its
 * sport and name, not by one competition. Stored one per line.
 */
data class FavouriteTeams(val keys: Set<String> = emptySet()) {
    fun follows(kind: SportKind, team: String) = key(kind, team) in keys

    fun toggled(kind: SportKind, team: String): FavouriteTeams =
        key(kind, team).let { k -> FavouriteTeams(if (k in keys) keys - k else keys + k) }

    /** The matches a followed team plays: what is being played first, then what comes next, then the latest results. */
    fun matches(all: List<SportMatch>): List<SportMatch> {
        if (keys.isEmpty()) return emptyList()
        val mine = all.filter { follows(it.league.kind, it.home.name) || follows(it.league.kind, it.away.name) }
        val (played, ahead) = mine.partition { it.state == com.sokoul.iptv.data.net.MatchState.Finished }
        return ahead.sortedWith(compareBy<SportMatch> { it.state != com.sokoul.iptv.data.net.MatchState.Live }.thenBy { it.start }) +
            played.sortedByDescending { it.start }
    }

    fun encode(): String = keys.sorted().joinToString("\n")

    companion object {
        fun key(kind: SportKind, team: String) = "${kind.name}:${team.replace('\n', ' ').trim()}"
        fun of(stored: String?) = FavouriteTeams(stored?.lines()?.filter { ':' in it }?.toSet().orEmpty())
        fun setting(profileId: Any) = "sport.teams.$profileId"
    }
}
