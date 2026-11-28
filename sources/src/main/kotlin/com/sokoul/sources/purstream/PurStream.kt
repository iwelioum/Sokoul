package com.sokoul.sources.purstream

import com.sokoul.iptv.data.debrid.ReleaseName
import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.MediaUrls
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.failureOf
import com.sokoul.sources.siteTrace
import com.sokoul.sources.traced
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InterruptedIOException
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * PurStream, as the Sokoul server's `routes/purstream.js` reads it: the API host from the site's status page, the work
 * found by its title and recognised by a TMDB image (or, failing that, by its exact title and year), then the film's or
 * episode's streams (HLS or files, with the site of the day as Referer and Sokoul's own media-player User-Agent).
 */
class PurStream(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int) -> TmdbClient.NamesAndImages?,
    private val now: () -> Long = System::currentTimeMillis,
    private val statusUrl: String = "https://purstream.wiki/api/status",
    private val fallbackApi: String = "https://api.purstream.id/api/v1",
    /** The API a status domain names, or null when it is not trusted ([apiBaseOf]); tests point it at a local server. */
    private val apiOf: (domain: String) -> String? = { apiBaseOf(it) },
) : WebSource {
    override val name = "PurStream"
    private val client = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var api: Pair<Long, String>? = null
    /** TMDB work → PurStream id; 0 when the site has no such work (kept for an hour, so as not to search again at once). */
    private val ids = ConcurrentHashMap<String, Pair<Long, Int>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    /** The film's or episode's streams, or null when PurStream has none or does not answer. */
    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        val kind = if (query.movie) "movie" else "tv"
        if (query.tmdbId <= 0) return null
        if (kind == "tv" && (query.season == null || query.episode == null)) return null
        val id = purstreamId(kind, query.tmdbId) ?: return null
        val path = if (kind == "movie") "/stream/$id" else "/stream/$id/episode?season=${query.season}&episode=${query.episode}"
        val items = (get(path) as? JsonObject)?.let(::items) ?: return null
        val sources = (items["sources"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        // The CDN (free.finepulfe.xyz, behind Cloudflare) answers 403 to some HTTP libraries' default agents (curl,
        // okhttp, Lavf on 2026-11-27) and serves a client that names itself ("Sokoul/1.1 (media player)" got 200): the
        // link carries the site of the day as Referer and Sokoul's own agent, so the relay and players say who they are.
        val headers = mapOf("Referer" to siteReferer(), "User-Agent" to MEDIA_USER_AGENT)
        return sources.mapNotNull { s ->
            val url = text(s["stream_url"]) ?: return@mapNotNull null
            val format = text(s["format"])?.lowercase()
            if (!MediaUrls.file(url, format)) return@mapNotNull null
            val label = text(s["source_name"]) ?: name
            SourceLink(name, label, url, ReleaseName.parse(label).language, format = MediaUrls.format(url, format), headers = headers)
        }
    }

    private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private suspend fun purstreamId(kind: String, tmdbId: Int): Int? {
        val key = "$kind:$tmdbId"
        ids[key]?.takeIf { it.first > now() }?.let { return it.second.takeIf { id -> id > 0 } }
        val work = tmdb(kind, tmdbId) ?: return null
        val queries = listOfNotNull(work.title, work.originalTitle).map { it.replace(Regex("[\\\\/]+"), " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }.distinct()
        if (queries.isEmpty()) return null
        var failed = false
        val found = ArrayList<JsonObject>()
        for (query in queries) {
            val answer = get("/search-bar/search/" + java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")) as? JsonObject
            if (answer == null) { failed = true; continue }
            val list = ((((items(answer))?.get("movies") as? JsonObject)?.get("items")) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            list.forEach { item -> if (found.none { it["id"] == item["id"] }) found += item }
        }
        // An unreachable search is not "absent": nothing is kept, the next play asks again.
        if (found.isEmpty() && failed) return null
        val ofKind = found.filter { text(it["type"]) == kind }
        val best = ofKind.firstOrNull { item -> posters(item).any { it in work.imagePaths } } ?: byTitleAndYear(ofKind, work)
        val id = text(best?.get("id"))?.toIntOrNull() ?: 0
        // A failed search beside one that found nothing is not kept as "absent" either.
        if (id <= 0 && failed) return null
        ids[key] = (now() + if (id > 0) DAY_MS else HOUR_MS) to id
        return id.takeIf { it > 0 }
    }

    /**
     * The one result whose title is the work's (French or original, accents and punctuation aside) and whose year is
     * the work's, give or take one: PurStream's poster is not always among TMDB's images. Two such results are a doubt,
     * and a doubt is no match.
     */
    private fun byTitleAndYear(candidates: List<JsonObject>, work: TmdbClient.NamesAndImages): JsonObject? {
        val year = work.year ?: return null
        val names = listOfNotNull(work.title, work.originalTitle).map(::normalized).filter { it.isNotEmpty() }.toSet()
        val matches = candidates.filter { item ->
            val itemYear = text(item["release_date"])?.take(4)?.toIntOrNull()
            normalized(text(item["title"]).orEmpty()) in names && itemYear != null && kotlin.math.abs(itemYear - year) <= 1
        }
        return matches.singleOrNull()
    }

    private fun normalized(title: String): String = Normalizer.normalize(title.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    /** The file names of PurStream's posters, as TMDB paths ("/abc.jpg"). */
    private fun posters(item: JsonObject): Set<String> = listOf("large_poster_path", "small_poster_path", "wallpaper_poster_path")
        .mapNotNull { (item[it] as? JsonPrimitive)?.contentOrNull }
        .mapNotNull { Regex("/([^/?]+\\.(?:jpg|png|webp))(?:\\?.*)?$", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        .map { "/$it" }.toSet()

    private fun items(answer: JsonObject): JsonObject? =
        if (text(answer["type"]) != "success") null else ((answer["data"] as? JsonObject)?.get("items") as? JsonObject)

    /** "https://purstream.vc/": the site the status page names, behind its API host. */
    private fun siteReferer(): String {
        val host = api?.second?.toHttpUrlOrNull()?.host?.removePrefix("api.") ?: DEFAULT_SITE
        return "https://$host/"
    }

    /** The API host named by the status page ("purstream.vc" → "https://api.purstream.vc/api/v1"), for five minutes. */
    private suspend fun apiBase(): String {
        api?.takeIf { it.first > now() }?.let { return it.second }
        val status = (fetch(statusUrl, noted = false) as? Fetched.Body)?.text
        val domain = status?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }?.let { text(it["domain"]) }
        val base = domain?.let(apiOf) ?: api?.second ?: fallbackApi
        api = (now() + STATUS_MS) to base
        return base
    }

    /**
     * The API's answer at [path], or null. When the API the status page names cannot be reached, the known API host is
     * asked once instead, and kept for the status period.
     */
    private suspend fun get(path: String): JsonElement? {
        val base = apiBase()
        val first = fetch(base + path, noted = base == fallbackApi)
        val answer = if (first is Fetched.Failed && base != fallbackApi) {
            api = (now() + STATUS_MS) to fallbackApi
            fetch(fallbackApi + path)
        } else first
        val body = (answer as? Fetched.Body)?.text ?: return null
        return body.trimStart().takeIf { it.startsWith("{") || it.startsWith("[") }
            ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() } ?: run {
            // A page in place of the API's JSON is a gate (an anti-bot page), not "no such work".
            siteTrace()?.note(SourceResult.BLOCKED)
            null
        }
    }

    private sealed interface Fetched {
        class Body(val text: String) : Fetched
        /** The site answered without content for us (a 404): an answer, not a failure. */
        data object Empty : Fetched
        class Failed(val reason: String) : Fetched
    }

    /** [url]'s answer; a failure is noted for the search unless [noted] is false (the caller has a fallback). */
    private suspend fun fetch(url: String, noted: Boolean = true): Fetched {
        val trace = siteTrace()?.takeIf { noted }
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext Fetched.Empty
            try {
                client.newCall(Request.Builder().url(u).header("User-Agent", USER_AGENT).header("Accept", "application/json").build()).execute().use { r ->
                    trace?.answer(u, r)
                    val failure = failureOf(r.code)
                    when {
                        failure != null -> Fetched.Failed(failure)
                        r.isSuccessful -> r.body?.string()?.takeIf { it.length <= MAX_RESPONSE }?.let { Fetched.Body(it) } ?: Fetched.Empty
                        else -> Fetched.Empty
                    }
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) {
                trace?.error(e)
                Fetched.Failed(if (e is InterruptedIOException) SourceResult.TIMEOUT else SourceResult.NETWORK)
            }
        }
    }

    internal companion object {
        const val STATUS_MS = 5 * 60_000L
        const val DEFAULT_SITE = "purstream.gg"
        const val HOUR_MS = 60 * 60_000L
        const val DAY_MS = 24 * HOUR_MS
        const val MAX_RESPONSE = 2 * 1024 * 1024
        /** What Sokoul's relay and players say they are when they read a stream. */
        const val MEDIA_USER_AGENT = "Sokoul/1.1 (media player)"
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
        private val SITE = Regex("^(?:api\\.)?(purstream\\.[a-z]{2,24})$")

        /**
         * The API the status page's domain names ("purstream.vc", "https://purstream.vc/" → "https://api.purstream.vc/api/v1"),
         * or null for anything that is not a PurStream domain over https: the status page is not trusted to send Sokoul
         * to another site.
         */
        fun apiBaseOf(domain: String): String? {
            val raw = domain.trim().lowercase()
            if (raw.startsWith("http://")) return null
            val host = raw.removePrefix("https://").trimEnd('/').takeIf { '/' !in it && ':' !in it && '@' !in it } ?: return null
            val site = SITE.matchEntire(host)?.groupValues?.get(1) ?: return null
            return "https://api.$site/api/v1"
        }
    }
}
