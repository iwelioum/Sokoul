package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.net.SportScoresParse
import com.sokoul.iptv.data.net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class RosterPlayer(val name: String, val jersey: String?, val position: String?, val age: Int?)

/** A game of the team's calendar; [score] sides only once it is played. */
data class TeamGame(val id: String, val date: Long, val home: String, val away: String, val homeScore: String?, val awayScore: String?, val played: Boolean)

/** A team: who plays for it, what comes next and what happened (sports-center 6.3). Empty where the provider is silent. */
data class TeamSheet(val players: List<RosterPlayer>, val next: List<TeamGame>, val results: List<TeamGame>, val provenance: SportProvenance) {
    val empty get() = players.isEmpty() && next.isEmpty() && results.isEmpty()
}

/** ESPN's public roster and schedule of a team. Pure parsing. */
object TeamSheetParse {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.objects(k: String) = (this[k] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun root(body: String) = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    /** The roster, flat (football, basketball) or grouped by position ({"items": [...]}). */
    fun players(body: String): List<RosterPlayer> = root(body)?.objects("athletes").orEmpty()
        .flatMap { a -> if (a["items"] is JsonArray) a.objects("items") else listOf(a) }
        .mapNotNull { p ->
            RosterPlayer(
                name = p.str("displayName") ?: p.str("fullName") ?: return@mapNotNull null,
                jersey = p.str("jersey"),
                position = p.obj("position")?.str("displayName")?.takeUnless { it.equals("unknown", true) },
                age = p.str("age")?.toIntOrNull(),
            )
        }.distinct()

    fun games(body: String): List<TeamGame> = root(body)?.objects("events").orEmpty().mapNotNull(::game)

    private fun game(e: JsonObject): TeamGame? {
        val c = e.objects("competitions").firstOrNull() ?: return null
        val sides = c.objects("competitors")
        val home = sides.firstOrNull { it.str("homeAway") == "home" } ?: return null
        val away = sides.firstOrNull { it.str("homeAway") == "away" } ?: return null
        val played = c.obj("status")?.obj("type")?.str("completed") == "true"
        fun name(s: JsonObject) = s.obj("team")?.let { it.str("shortDisplayName") ?: it.str("displayName") }
        // A schedule writes the score as an object, a scoreboard as a string.
        fun score(s: JsonObject) = if (!played) null else s.obj("score")?.str("displayValue") ?: s.str("score")
        return TeamGame(
            id = e.str("id") ?: return null,
            date = e.str("date")?.let(SportScoresParse::parseDate) ?: return null,
            home = name(home) ?: return null,
            away = name(away) ?: return null,
            homeScore = score(home),
            awayScore = score(away),
            played = played,
        )
    }

    /** The next games soonest first, the results latest first; [now] sets aside a game never played (postponed). */
    fun sheet(players: List<RosterPlayer>, games: List<TeamGame>, now: Long, provenance: SportProvenance, keep: Int = 5): TeamSheet {
        val all = games.distinctBy { it.id }
        return TeamSheet(
            players,
            next = all.filter { !it.played && it.date > now - IN_PLAY_MS }.sortedBy { it.date }.take(keep),
            results = all.filter { it.played }.sortedByDescending { it.date }.take(keep),
            provenance = provenance,
        )
    }

    private const val IN_PLAY_MS = 4 * 3_600_000L
}

/** Reads a team's sheet; each part that does not answer is simply empty. */
class TeamSheets(private val http: OkHttpClient) {
    suspend fun load(league: SportLeague, teamId: String, now: Long = System.currentTimeMillis()): TeamSheet = withContext(Dispatchers.IO) {
        coroutineScope {
            val base = "https://site.api.espn.com/apis/site/v2/sports/${league.path}/teams/$teamId"
            val roster = async { get("$base/roster") }
            val played = async { get("$base/schedule") }
            // Football splits the calendar: without this the games to come are missing.
            val coming = async { get("$base/schedule?fixture=true") }
            TeamSheetParse.sheet(
                roster.await()?.let(TeamSheetParse::players).orEmpty(),
                listOfNotNull(played.await(), coming.await()).flatMap(TeamSheetParse::games),
                now, SportProvenance("ESPN", now, teamId),
            )
        }
    }

    private suspend fun get(url: String): String? = try {
        http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).await().use { r ->
            if (r.isSuccessful) r.body.string() else null
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
