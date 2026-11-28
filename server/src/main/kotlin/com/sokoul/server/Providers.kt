package com.sokoul.server

import kotlinx.serialization.Serializable
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** On what basis Sokoul may use a provider (docs/providers/PROVIDER_COMPLIANCE.md). */
enum class Rights(val wire: String) {
    /** A public API used under its terms with the user's own key. */
    LICENSED_API("licensed_api"),

    /** The user's own paid account or subscription (Real-Debrid, IPTV). */
    OWN_SUBSCRIPTION("own_subscription"),

    /** A site whose right to distribute what it shows is not established. Gated by [ProviderPolicy]. */
    UNVERIFIED_SITE("unverified_site"),
}

/** Who may use a gated provider. */
enum class ProviderAccess(val wire: String) {
    OFF("off"), OWNER("owner"), ALL("all");

    fun allows(role: Role): Boolean = when (this) {
        OFF -> false
        OWNER -> role == Role.OWNER
        ALL -> true
    }

    companion object {
        fun of(wire: String): ProviderAccess? = entries.firstOrNull { it.wire == wire }
    }
}

/** One outside service the server talks to. [sends] says what leaves the server; [terms] is the page that governs it. */
data class Provider(
    val id: String,
    val name: String,
    val kind: String,
    val rights: Rights,
    val sends: String,
    val terms: String?,
) {
    val gated: Boolean get() = rights == Rights.UNVERIFIED_SITE
}

/** The server-side registry (Phase 3). The apps' own providers are listed in docs/providers/API_INVENTORY.md. */
object Providers {
    val ALL: List<Provider> = listOf(
        Provider("tmdb", "TMDB", "catalogue", Rights.LICENSED_API, "titles searched, ids, language", "https://www.themoviedb.org/api-terms-of-use"),
        Provider("realdebrid", "Real-Debrid", "debrid", Rights.OWN_SUBSCRIPTION, "links to unlock, with the user's token", "https://real-debrid.com/terms"),
        Provider("iptv", "IPTV", "live", Rights.OWN_SUBSCRIPTION, "the user's provider login", null),
        Provider("opensubtitles", "OpenSubtitles", "subtitles", Rights.LICENSED_API, "title ids, language", "https://www.opensubtitles.com/en/terms"),
        Provider("subdl", "Subdl", "subtitles", Rights.LICENSED_API, "title ids, language", "https://subdl.com"),
        Provider("anilist", "AniList", "anime", Rights.LICENSED_API, "anime titles searched", "https://docs.anilist.co/guide/terms-of-use"),
        Provider("mangadex", "MangaDex", "manga", Rights.LICENSED_API, "manga ids", "https://api.mangadex.org/docs/"),
        Provider("espn", "ESPN scores", "sports", Rights.LICENSED_API, "nothing personal", null),
        Provider("footballdata", "football-data.org", "sports", Rights.LICENSED_API, "competition and match ids, with the user's token", "https://www.football-data.org/client/register"),
        Provider("apifootball", "API-Football", "sports", Rights.LICENSED_API, "match ids, with the user's key", "https://www.api-football.com"),
        Provider("scorebat", "ScoreBat", "sports", Rights.LICENSED_API, "the user's token", "https://www.scorebat.com/video-api/"),
        Provider("purstream", "PurStream", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("coflix", "Coflix", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("fstream", "FStream", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("voirdrama", "VoirDrama", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("animesama", "AnimeSama", "streaming site", Rights.UNVERIFIED_SITE, "anime names", null),
        Provider("cpasmal", "Cpasmal", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("wiflix", "Wiflix", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("swiftflow", "SwiftFlow", "streaming site", Rights.UNVERIFIED_SITE, "TMDB ids", null),
        Provider("omega", "Omega", "streaming site", Rights.UNVERIFIED_SITE, "TMDB id and IMDb id", null),
        Provider("kisskh", "KissKH", "streaming site", Rights.UNVERIFIED_SITE, "title names; the viewer's browser opens the episode in 2ivdeo.buzz's player", null),
        Provider("j1f", "J1F", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("streamed", "Sports streams", "streaming site", Rights.UNVERIFIED_SITE, "event ids, through the legacy backend", null),
    )

    fun byId(id: String): Provider? = ALL.firstOrNull { it.id == id }

    /**
     * The licensed service an outgoing request goes to, by host; null for anything else (the sites, the hosts, IPTV
     * providers, whose addresses vary). [tmdbHost] is the configured TMDB address (tests point it at a fake).
     */
    fun idOfHost(host: String, tmdbHost: String = "api.themoviedb.org"): String? {
        fun under(domain: String) = host == domain || host.endsWith(".$domain")
        return when {
            host == tmdbHost || under("themoviedb.org") -> "tmdb"
            under("real-debrid.com") -> "realdebrid"
            under("opensubtitles.com") || under("opensubtitles.org") -> "opensubtitles"
            under("subdl.com") -> "subdl"
            under("anilist.co") -> "anilist"
            under("mangadex.org") || under("mangadex.network") -> "mangadex"
            under("espn.com") -> "espn"
            under("football-data.org") -> "footballdata"
            under("api-sports.io") -> "apifootball"
            under("scorebat.com") -> "scorebat"
            else -> null
        }
    }

    /** Providers whose calls the server cannot count: IPTV goes to each user's own provider, sports to the legacy backend. */
    val UNCOUNTED = setOf("iptv", "streamed")

    /** The policy id of a web source, from its display name (`Coflix` → `coflix`). */
    fun idOf(sourceName: String): String = sourceName.lowercase().filter { it.isLetterOrDigit() }

    const val SPORTS = "streamed"
}

@Serializable data class ProviderBody(
    val id: String, val name: String, val kind: String, val rights: String, val sends: String, val terms: String?,
    val access: String?,
)

@Serializable data class ProviderAccessRequest(val access: String)

/** What the caller may use: each gated provider by id, and the rule for a site the registry does not know. */
@Serializable data class AllowedSourcesBody(val sources: Map<String, Boolean>, val unknownAllowed: Boolean)

/**
 * Who may use each gated provider. A provider without a row takes the default: [ProviderAccess.OWNER] for every
 * unverified site, including one the registry does not know yet, so a new site never reaches members unnoticed.
 */
class ProviderPolicy(private val db: Database, private val nowMillis: () -> Long) {
    /** Read on every outgoing call to a licensed service: kept in memory, written through. */
    private val stored = java.util.concurrent.ConcurrentHashMap<String, ProviderAccess>().apply {
        db.query("SELECT provider, access FROM provider_policy") { it.getString(1) to ProviderAccess.of(it.getString(2)) }
            .forEach { (id, access) -> if (access != null) put(id, access) }
    }

    /**
     * A licensed service is on for everyone unless the owner switched it off (the kill switch, control centre);
     * an unverified site follows the owner's choice, [ProviderAccess.OWNER] by default.
     */
    fun access(id: String): ProviderAccess {
        val provider = Providers.byId(id)
        if (provider != null && !provider.gated) return if (stored[id] == ProviderAccess.OFF) ProviderAccess.OFF else ProviderAccess.ALL
        return stored[id] ?: ProviderAccess.OWNER
    }

    fun allows(id: String, role: Role): Boolean = access(id).allows(role)

    /** False only for a licensed service the owner switched off. */
    fun isOn(id: String): Boolean = stored[id] != ProviderAccess.OFF || Providers.byId(id)?.gated == true

    fun set(id: String, access: ProviderAccess) {
        val provider = Providers.byId(id) ?: throw ApiError(404, "not_found")
        // A licensed service is on or off: its own terms and each user's key already decide who uses it.
        if (!provider.gated && access == ProviderAccess.OWNER) throw ApiError(400, "on_or_off")
        db.update(
            "INSERT INTO provider_policy (provider, access, updated_at) VALUES (?, ?, ?) " +
                "ON CONFLICT(provider) DO UPDATE SET access = excluded.access, updated_at = excluded.updated_at",
            id, access.wire, nowMillis(),
        )
        stored[id] = access
    }

    /** For the apps: they read some sites themselves and follow the owner's choice when signed in to an account. */
    fun allowedFor(role: Role): AllowedSourcesBody = AllowedSourcesBody(
        Providers.ALL.filter { it.gated }.associate { it.id to allows(it.id, role) },
        unknownAllowed = ProviderAccess.OWNER.allows(role),
    )

    fun list(): List<ProviderBody> = Providers.ALL.map { p ->
        ProviderBody(p.id, p.name, p.kind, p.rights.wire, p.sends, p.terms, if (p.gated) access(p.id).wire else null)
    }
}

/** Calls and failures per provider over the last 24 hours, by the hour, in memory (the control centre's "use"). */
class ProviderUsage(private val nowMillis: () -> Long) {
    private class Hour(val hour: Long) { var calls = 0; var failures = 0 }

    private val hours = HashMap<String, ArrayDeque<Hour>>()

    fun record(id: String, ok: Boolean): Unit = synchronized(hours) {
        val now = nowMillis() / HOUR
        val queue = hours.getOrPut(id) { ArrayDeque() }
        val slot = queue.lastOrNull()?.takeIf { it.hour == now } ?: Hour(now).also { queue.addLast(it) }
        slot.calls++
        if (!ok) slot.failures++
        while (queue.first().hour <= now - 24) queue.removeFirst()
    }

    /** (calls, failures) in the last 24 hours. */
    fun lastDay(id: String): Pair<Int, Int> = synchronized(hours) {
        val now = nowMillis() / HOUR
        val recent = hours[id].orEmpty().filter { it.hour > now - 24 }
        recent.sumOf { it.calls } to recent.sumOf { it.failures }
    }

    private companion object { const val HOUR = 3_600_000L }
}

/** Thrown before a call to a provider the owner switched off; callers treat it as that service being unreachable. */
class ProviderOffException(val provider: String) : IOException("provider_off: $provider")

/**
 * On the server's outgoing client: refuses calls to a licensed service the owner switched off, and counts the
 * others. A failure is a network error or a 5xx/429 answer; a refused key (401/403) is the user's, not the service's.
 */
class ProviderGate(
    private val idOfHost: (String) -> String?,
    private val isOn: (String) -> Boolean,
    private val usage: ProviderUsage,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val id = idOfHost(chain.request().url.host) ?: return chain.proceed(chain.request())
        if (!isOn(id)) throw ProviderOffException(id)
        val response = try {
            chain.proceed(chain.request())
        } catch (e: IOException) {
            usage.record(id, false)
            throw e
        }
        usage.record(id, response.code < 500 && response.code != 429)
        return response
    }
}
