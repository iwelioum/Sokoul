package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportScoresParse
import com.sokoul.iptv.data.net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A Formula 1 session has no two sides: a time, and once run an order of drivers (sports-center 2.3). */
enum class F1SessionKind { Practice1, Practice2, Practice3, SprintQualifying, Sprint, Qualifying, Race, Other }

data class F1Place(val position: Int, val driver: String, val flag: String?)

data class F1Session(
    val id: String,
    val kind: F1SessionKind,
    val start: Long,
    val status: EventStatus,
    /** Empty until the session is run, or when the provider gives no order. */
    val classification: List<F1Place>,
)

data class F1Weekend(
    val id: String,
    val name: String,
    val circuit: String?,
    val place: String?,
    val sessions: List<F1Session>,
    val provenance: SportProvenance,
)

/** ESPN's public Formula 1 scoreboard: the weekend under way, or the next one. Pure parsing. */
object Formula1Parse {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.objects(k: String) = (this[k] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    fun weekends(body: String, fetchedAt: Long): List<F1Weekend> = runCatching {
        (json.parseToJsonElement(body) as JsonObject).objects("events").mapNotNull { weekend(it, fetchedAt) }
    }.getOrDefault(emptyList())

    private fun weekend(e: JsonObject, fetchedAt: Long): F1Weekend? {
        val id = e.str("id") ?: return null
        val sessions = e.objects("competitions").mapNotNull(::session).sortedBy { it.start }
        if (sessions.isEmpty()) return null
        val circuit = e.obj("circuit")
        val address = circuit?.obj("address")
        return F1Weekend(
            id = id,
            name = e.str("name") ?: e.str("shortName") ?: return null,
            circuit = circuit?.str("fullName"),
            place = listOfNotNull(address?.str("city"), address?.str("country")).distinct().joinToString(", ").takeIf { it.isNotEmpty() },
            sessions = sessions,
            provenance = SportProvenance("ESPN", fetchedAt, id),
        )
    }

    private fun session(c: JsonObject): F1Session? {
        val id = c.str("id") ?: return null
        val start = c.str("date")?.let(SportScoresParse::parseDate) ?: return null
        val type = c.obj("status")?.obj("type")
        val status = when (type?.str("state")) {
            "pre" -> EventStatus.Scheduled
            "in" -> EventStatus.Live
            "post" -> if (type.str("completed") == "false") EventStatus.Postponed else EventStatus.Finished
            else -> EventStatus.Postponed
        }
        val order = if (!status.started) emptyList() else c.objects("competitors").mapNotNull { x ->
            val position = x.str("order")?.toIntOrNull() ?: return@mapNotNull null
            val athlete = x.obj("athlete") ?: return@mapNotNull null
            F1Place(position, athlete.str("displayName") ?: return@mapNotNull null, athlete.obj("flag")?.str("href"))
        }.sortedBy { it.position }
        return F1Session(id, kind(c.obj("type")?.str("abbreviation")), start, status, order)
    }

    private fun kind(abbreviation: String?) = when (abbreviation?.uppercase()) {
        "FP1" -> F1SessionKind.Practice1
        "FP2" -> F1SessionKind.Practice2
        "FP3" -> F1SessionKind.Practice3
        "SS", "SQ" -> F1SessionKind.SprintQualifying
        "SR", "SPRINT" -> F1SessionKind.Sprint
        "QUAL" -> F1SessionKind.Qualifying
        "RACE" -> F1SessionKind.Race
        else -> F1SessionKind.Other
    }
}

/** The current weekend, kept a minute; the last one read is kept when the provider does not answer. */
class Formula1(private val http: OkHttpClient) {
    @Volatile private var kept: Pair<Long, List<F1Weekend>>? = null

    suspend fun weekends(force: Boolean = false, now: Long = System.currentTimeMillis()): List<F1Weekend> {
        kept?.takeIf { !force && now - it.first < KEEP_MS }?.let { return it.second }
        val read = withContext(Dispatchers.IO) {
            try {
                val url = "https://site.api.espn.com/apis/site/v2/sports/racing/f1/scoreboard?region=fr&lang=fr"
                http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).await().use { r ->
                    if (r.isSuccessful) Formula1Parse.weekends(r.body.string(), now) else emptyList()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
        if (read.isNotEmpty()) kept = now to read
        return kept?.second.orEmpty()
    }

    private companion object {
        const val KEEP_MS = 60_000L
    }
}
