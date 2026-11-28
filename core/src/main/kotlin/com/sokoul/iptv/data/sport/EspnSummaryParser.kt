package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.net.SportScoresParse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * ESPN's public match summary (`site.api.espn.com/apis/site/v2/sports/{sport}/{league}/summary?event={id}`, no key),
 * football and basketball, read as a [MatchDetail]. Pure: tested on trimmed recorded answers. What the answer does not
 * hold stays empty.
 */
object EspnSummaryParser {
    const val PROVIDER = "ESPN"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonElement?.o() = this as? JsonObject
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    fun parse(body: String, league: SportLeague?, fetchedAt: Long): MatchDetail? =
        runCatching { json.parseToJsonElement(body).o() }.getOrNull()?.let { parse(it, league, fetchedAt) }

    fun parse(root: JsonObject, league: SportLeague?, fetchedAt: Long): MatchDetail? {
        val header = root.obj("header") ?: return null
        val competition = header.arr("competitions").firstOrNull() ?: return null
        val id = header.str("id") ?: competition.str("id") ?: return null
        val kickoff = competition.str("date")?.let(SportScoresParse::parseDate) ?: return null
        val sides = competition.arr("competitors")
        val homeJson = sides.firstOrNull { it.str("homeAway") == "home" } ?: sides.getOrNull(0) ?: return null
        val awayJson = sides.firstOrNull { it.str("homeAway") == "away" } ?: sides.getOrNull(1) ?: return null
        val status = status(competition.obj("status"))
        val home = team(homeJson, status) ?: return null
        val away = team(awayJson, status) ?: return null
        val clock = if (status.inPlay) competition.obj("status")?.let { s ->
            s.str("displayClock")?.takeIf { it != "0'" && it != "0:00" } ?: s.obj("type")?.str("shortDetail")
        } else null
        val venue = root.obj("gameInfo")?.obj("venue")?.str("fullName")
        val broadcasts = root.arr("broadcasts").mapNotNull { it.obj("media")?.str("name") ?: it.obj("media")?.str("shortName") }.distinct()
        val event = SportEvent(id, league, kickoff, status, home, away, clock, venue, broadcasts, SportProvenance(PROVIDER, fetchedAt, id))
        return MatchDetail(
            event = event,
            keyEvents = root.arr("keyEvents").mapNotNull(::keyEvent),
            lineups = root.arr("rosters").mapNotNull(::lineup),
            stats = stats(root.obj("boxscore"), home.id, away.id),
            headToHead = headToHead(root, kickoff),
            form = root.arr("lastFiveGames").mapNotNull { f ->
                val teamId = f.obj("team")?.str("id") ?: return@mapNotNull null
                teamId to f.arr("events").mapNotNull(::formGame)
            }.toMap(),
            standings = root.obj("standings")?.arr("groups").orEmpty().flatMap { g -> g.obj("standings")?.arr("entries").orEmpty() }.mapNotNull(::standing),
            headlines = root.obj("news")?.arr("articles").orEmpty().mapNotNull { it.str("headline") }.take(MAX_HEADLINES),
        )
    }

    fun status(s: JsonObject?): EventStatus {
        val type = s?.obj("type")
        val name = type?.str("name").orEmpty()
        return when {
            name.contains("POSTPONED") || name.contains("CANCELED") || name.contains("SUSPENDED") || name.contains("ABANDONED") -> EventStatus.Postponed
            name == "STATUS_HALFTIME" -> EventStatus.HalfTime
            type?.str("state") == "in" -> EventStatus.Live
            type?.str("state") == "post" -> EventStatus.Finished
            else -> EventStatus.Scheduled
        }
    }

    private fun team(c: JsonObject, status: EventStatus): EventTeam? {
        val t = c.obj("team") ?: return null
        val name = t.str("shortDisplayName") ?: t.str("displayName") ?: t.str("name") ?: return null
        val logo = t.str("logo") ?: t.arr("logos").firstOrNull()?.str("href")
        // Before kick-off ESPN may write "0": no score is said until the match has started.
        return EventTeam(t.str("id") ?: c.str("id"), name, t.str("abbreviation"), logo, c.str("score")?.takeIf { status.started })
    }

    private fun keyEvent(e: JsonObject): KeyEvent? {
        val type = e.obj("type")?.str("type").orEmpty()
        val text = e.obj("type")?.str("text").orEmpty().lowercase()
        val kind = when {
            type == "own-goal" || text.contains("own goal") -> KeyEventKind.OwnGoal
            type.startsWith("penalty---scored") || (type.startsWith("goal") && text.contains("penalty")) -> KeyEventKind.PenaltyGoal
            type.startsWith("penalty") -> KeyEventKind.PenaltyMissed
            type.startsWith("goal") -> KeyEventKind.Goal
            type == "yellow-card" -> KeyEventKind.YellowCard
            type == "red-card" || type == "yellow-red-card" -> KeyEventKind.RedCard
            type == "substitution" -> KeyEventKind.Substitution
            else -> return null // kickoff, halftime, end of time: the status says it
        }
        val people = e.arr("participants").mapNotNull { it.obj("athlete")?.str("displayName") }
        return KeyEvent(kind, e.obj("clock")?.str("displayValue"), e.obj("period")?.str("number")?.toIntOrNull(),
            e.obj("team")?.str("id"), people.getOrNull(0), people.getOrNull(1))
    }

    private fun lineup(r: JsonObject): Lineup? {
        val team = r.obj("team") ?: return null
        val name = team.str("shortDisplayName") ?: team.str("displayName") ?: return null
        val players = r.arr("roster").mapNotNull { p ->
            val n = p.obj("athlete")?.str("displayName") ?: return@mapNotNull null
            LineupPlayer(n, p.str("jersey"), p.obj("position")?.str("abbreviation"), p.str("starter") == "true")
        }
        if (players.isEmpty()) return null
        return Lineup(team.str("id"), name, r.str("formation"), players)
    }

    private fun stats(box: JsonObject?, homeId: String?, awayId: String?): List<TeamStat> {
        val teams = box?.arr("teams").orEmpty()
        fun side(id: String?, index: Int) = teams.firstOrNull { id != null && it.obj("team")?.str("id") == id } ?: teams.getOrNull(index)
        val home = side(homeId, 0)?.arr("statistics").orEmpty()
        val away = side(awayId, 1)?.arr("statistics").orEmpty()
        val keys = (home + away).mapNotNull { it.str("name") }.distinct()
        return keys.mapNotNull { key ->
            val h = home.firstOrNull { it.str("name") == key }
            val a = away.firstOrNull { it.str("name") == key }
            val label = h?.str("label") ?: a?.str("label") ?: h?.str("displayName") ?: return@mapNotNull null
            TeamStat(key, label, h?.str("displayValue"), a?.str("displayValue")).takeIf { it.home != null || it.away != null }
        }
    }

    private fun headToHead(root: JsonObject, kickoff: Long): List<PastGame> {
        // Football gives "seasonseries" of type head-to-head; basketball gives "headToHeadGames" or the season series.
        val series = root.arr("seasonseries").flatMap { it.arr("events") } + root.arr("headToHeadGames").flatMap { it.arr("events") }
        return series.mapNotNull { e ->
            val sides = e.arr("competitors")
            val h = sides.firstOrNull { it.str("homeAway") == "home" } ?: return@mapNotNull null
            val a = sides.firstOrNull { it.str("homeAway") == "away" } ?: return@mapNotNull null
            val hn = h.obj("team")?.str("displayName") ?: return@mapNotNull null
            val an = a.obj("team")?.str("displayName") ?: return@mapNotNull null
            PastGame(e.str("date")?.let(SportScoresParse::parseDate), hn, an, h.str("score"), a.str("score"), null)
        }
            // A season series also lists the games still to come, with 0–0 scores: only what was played before counts.
            .filter { g -> g.date != null && g.date < kickoff }
            .distinctBy { it.date to it.home }.take(MAX_PAST)
    }

    private fun formGame(e: JsonObject): PastGame? {
        val score = e.str("score")
        val opponent = e.obj("opponent")?.str("displayName") ?: return null
        val away = e.str("atVs") == "@"
        return PastGame(
            date = e.str("gameDate")?.let(SportScoresParse::parseDate),
            home = if (away) opponent else "",
            away = if (away) "" else opponent,
            homeScore = e.str("homeTeamScore") ?: score?.substringBefore('-'),
            awayScore = e.str("awayTeamScore") ?: score?.substringAfter('-', ""),
            competition = e.str("leagueName"),
            result = e.str("gameResult")?.takeIf { it in setOf("W", "D", "L") },
        )
    }

    private fun standing(e: JsonObject): StandingRow? {
        val team = e.str("team") ?: e.obj("team")?.str("displayName") ?: return null
        val stats = e.arr("stats")
        fun stat(name: String) = stats.firstOrNull { it.str("name") == name }
        fun int(name: String) = stat(name)?.str("displayValue")?.toIntOrNull() ?: stat(name)?.str("value")?.toDoubleOrNull()?.toInt()
        return StandingRow(int("rank"), e.str("id"), team, int("gamesPlayed"), int("wins"), int("ties"), int("losses"),
            stat("pointDifferential")?.str("displayValue"), int("points"))
    }

    private const val MAX_HEADLINES = 5
    private const val MAX_PAST = 5
}
