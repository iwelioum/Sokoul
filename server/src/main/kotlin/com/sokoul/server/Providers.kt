package com.sokoul.server

import kotlinx.serialization.Serializable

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
        Provider("purstream", "PurStream", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("coflix", "Coflix", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("fstream", "FStream", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("voirdrama", "VoirDrama", "streaming site", Rights.UNVERIFIED_SITE, "title names", null),
        Provider("animesama", "AnimeSama", "streaming site", Rights.UNVERIFIED_SITE, "anime names", null),
        Provider("streamed", "Sports streams", "streaming site", Rights.UNVERIFIED_SITE, "event ids, through the legacy backend", null),
    )

    fun byId(id: String): Provider? = ALL.firstOrNull { it.id == id }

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
    fun access(id: String): ProviderAccess {
        val provider = Providers.byId(id)
        if (provider != null && !provider.gated) return ProviderAccess.ALL
        return db.query("SELECT access FROM provider_policy WHERE provider = ?", id) { ProviderAccess.of(it.getString(1)) }
            .singleOrNull() ?: ProviderAccess.OWNER
    }

    fun allows(id: String, role: Role): Boolean = access(id).allows(role)

    fun set(id: String, access: ProviderAccess) {
        val provider = Providers.byId(id) ?: throw ApiError(404, "not_found")
        if (!provider.gated) throw ApiError(400, "not_gated")
        db.update(
            "INSERT INTO provider_policy (provider, access, updated_at) VALUES (?, ?, ?) " +
                "ON CONFLICT(provider) DO UPDATE SET access = excluded.access, updated_at = excluded.updated_at",
            id, access.wire, nowMillis(),
        )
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
