package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague

/**
 * The Sports Center's model, one for every provider (openspec/changes/sports-center). A field a provider does not give
 * stays null or empty: nothing here is ever guessed or filled in.
 */
enum class EventStatus { Scheduled, Live, HalfTime, Finished, Postponed;
    val started get() = this == Live || this == HalfTime || this == Finished
    val inPlay get() = this == Live || this == HalfTime
}

/**
 * Where a piece of data comes from: the provider's name, when it was read, and the provider's own id for the thing (no
 * URL, no key: it is shown and logged).
 */
data class SportProvenance(val provider: String, val fetchedAt: Long, val sourceId: String)

/** One side of a match. [score] only when the provider gives one. */
data class EventTeam(
    val id: String?,
    val name: String,
    val abbr: String?,
    val logo: String?,
    val score: String? = null,
    /** The club's colour (0xFFRRGGBB), when the provider gives one. */
    val color: Long? = null,
)

data class SportEvent(
    val id: String,
    val league: SportLeague?,
    val kickoff: Long,
    val status: EventStatus,
    val home: EventTeam,
    val away: EventTeam,
    /** "33'", "Q3 4:12": only while in play. */
    val clock: String?,
    val venue: String?,
    val broadcasts: List<String>,
    val provenance: SportProvenance,
)

enum class KeyEventKind { Goal, OwnGoal, PenaltyGoal, PenaltyMissed, YellowCard, RedCard, Substitution, Other }

/** A moment of the match as the provider lists it. For a substitution [player] comes on and [other] goes off. */
data class KeyEvent(
    val kind: KeyEventKind,
    val minute: String?,
    val period: Int?,
    val teamId: String?,
    val player: String?,
    val other: String?,
)

data class LineupPlayer(val name: String, val jersey: String?, val position: String?, val starter: Boolean)

data class Lineup(val teamId: String?, val teamName: String, val formation: String?, val players: List<LineupPlayer>) {
    val starters get() = players.filter { it.starter }
    val bench get() = players.filterNot { it.starter }
}

/** A statistic for both sides, by the provider's own key ("possessionPct"), with its label as the provider writes it. */
data class TeamStat(val key: String, val label: String, val home: String?, val away: String?)

/** A past game: head-to-head or a team's form. [result] is W, D or L for the team it was asked for, when known. */
data class PastGame(
    val date: Long?,
    val home: String,
    val away: String,
    val homeScore: String?,
    val awayScore: String?,
    val competition: String?,
    val result: String? = null,
)

data class StandingRow(
    val rank: Int?,
    val teamId: String?,
    val team: String,
    val played: Int?,
    val won: Int?,
    val drawn: Int?,
    val lost: Int?,
    val goalDifference: String?,
    val points: Int?,
)

/** All the Match Center shows for one match. */
data class MatchDetail(
    val event: SportEvent,
    val keyEvents: List<KeyEvent> = emptyList(),
    val lineups: List<Lineup> = emptyList(),
    val stats: List<TeamStat> = emptyList(),
    val headToHead: List<PastGame> = emptyList(),
    /** Recent games by team id. */
    val form: Map<String, List<PastGame>> = emptyMap(),
    val standings: List<StandingRow> = emptyList(),
    val headlines: List<String> = emptyList(),
)
