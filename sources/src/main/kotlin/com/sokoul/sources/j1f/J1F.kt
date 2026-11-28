package com.sokoul.sources.j1f

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.failureOf
import com.sokoul.sources.hostOf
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.text.Normalizer
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * 1J1F's ordinary WordPress pages and player metadata (DooPlay search API, then the film's `J1F_SRV` or the season's
 * `j1fEpsData`). No proxy or browser impersonation is used.
 *
 * The site rotates domains by a permanent redirect from the old one (`1jour1film1126.shop` -> `1jour1film1126b.shop`).
 * The home page is read first: a redirect is followed only to an https address of the same site ([family]), which is
 * then kept with the search nonce for [HOME_TTL_MS]; a redirect elsewhere is [SourceResult.HOST_CHANGED].
 *
 * Seen 2026-11-27: the home page, the search API and the show pages answer, but film and season pages are behind a
 * Cloudflare managed challenge (403 "Just a moment..."). That challenge is not worked around: it is
 * [SourceResult.BLOCKED].
 */
class J1F(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    site: String = DEFAULT_SITE,
    private val family: Regex = FAMILY,
    private val now: () -> Long = System::currentTimeMillis,
) : WebSource {
    override val name = "J1F"
    private val client = http.newBuilder().callTimeout(15, TimeUnit.SECONDS).followRedirects(true).build()
    private val start = site.toHttpUrlOrNull()?.root() ?: error("Invalid J1F site")

    private class Home(val base: HttpUrl, val nonce: String, val at: Long)
    @Volatile private var kept: Home? = null

    override suspend fun find(query: SourceQuery): SourceResult = traced {
        val kind = if (query.movie) "movie" else "tv"
        val season = if (query.movie) null else query.season ?: return@traced null
        val episode = if (query.movie) null else query.episode ?: return@traced null
        val details = tmdb(kind, query.tmdbId, "fr-FR") ?: tmdb(kind, query.tmdbId, "en-US") ?: return@traced null
        val titles = listOfNotNull(details.title, details.originalTitle).map(String::trim).filter(String::isNotEmpty).distinct()
        if (titles.isEmpty()) return@traced null
        val site = home() ?: return@traced null
        val base = site.base
        var hit: Hit? = null
        for (title in titles) {
            val url = base.newBuilder().addPathSegments("wp-json/dooplay/search/")
                .addQueryParameter("keyword", title).addQueryParameter("nonce", site.nonce).build()
            val json = page(url, base) ?: continue
            hit = pick(parseSearch(json, base), titles, query.movie, details.year, details.imagePaths)
            if (hit != null) break
        }
        val selected = hit ?: return@traced null
        if (query.movie) {
            val html = page(selected.url, base) ?: return@traced null
            playersFromScripts(html, "J1F_SRV", selected.url)
        } else {
            val show = page(selected.url, base) ?: return@traced null
            val seasonUrl = seasonPage(show, selected.url, season ?: return@traced null) ?: return@traced null
            val seasonHtml = page(seasonUrl, selected.url) ?: return@traced null
            playersFromScripts(seasonHtml, "j1fEpsData", seasonUrl, episode)
        }
    }

    /** The site's address and search nonce: the kept ones while fresh, else read from the home page. */
    private suspend fun home(): Home? {
        kept?.let { if (now() - it.at < HOME_TTL_MS) return it }
        val last = kept?.base
        val read = (if (last != null && last != start) readHome(last) else null) ?: readHome(start)
        kept = read
        return read
    }

    private suspend fun readHome(from: HttpUrl): Home? {
        val answer = fetch(from, from) ?: return null
        val base = answer.url.root()
        if (base.host != from.host && !sameSite(base, from)) {
            siteTrace()?.note(SourceResult.HOST_CHANGED)
            return null
        }
        val nonce = nonceOf(answer.body) ?: return null
        return Home(base, nonce, now())
    }

    private fun sameSite(target: HttpUrl, from: HttpUrl): Boolean =
        (target.scheme == "https" || target.scheme == from.scheme) && target.username.isEmpty() && target.password.isEmpty() &&
            family.containsMatchIn(target.host)

    /** The DooPlay search nonce (`dtGonza`), in a plain or a `data:` base64 script. */
    internal fun nonceOf(html: String): String? = (decodedScripts(html) + html).asSequence()
        .filter { it.contains("dooplay/search") }
        .mapNotNull { Regex("\"nonce\"\\s*:\\s*\"([A-Za-z0-9]+)\"").find(it.substringAfter("dtGonza", it))?.groupValues?.get(1) }
        .firstOrNull()

    /** A page of the site; a redirect to another site is [SourceResult.HOST_CHANGED] (and the home is read again next time). */
    private suspend fun page(url: HttpUrl, referer: HttpUrl): String? {
        val answer = fetch(url, referer) ?: return null
        if (answer.url.host != url.host && !sameSite(answer.url, url)) {
            kept = null
            siteTrace()?.note(SourceResult.HOST_CHANGED)
            return null
        }
        return answer.body
    }

    private class Answer(val url: HttpUrl, val body: String)

    private suspend fun fetch(url: HttpUrl, referer: HttpUrl): Answer? = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Referer", referer.toString()).build())
                .execute().use { response ->
                    val body = response.body?.string()
                    val trace = siteTrace()
                    if (!response.isSuccessful) failureOf(response.code)?.let { trace?.note(it) }
                    if (body != null && CHALLENGE.containsMatchIn(body)) trace?.note(SourceResult.BLOCKED)
                    body?.takeIf { response.isSuccessful && !CHALLENGE.containsMatchIn(it) }?.let { Answer(response.request.url, it) }
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            siteTrace()?.error(error)
            null
        }
    }

    internal data class Hit(val title: String, val url: HttpUrl, val movie: Boolean, val year: Int? = null, val poster: String? = null)

    internal fun parseSearch(raw: String, base: HttpUrl): List<Hit> = runCatching {
        val json = Json.parseToJsonElement(raw) as? JsonObject ?: return@runCatching emptyList<Hit>()
        json.values.mapNotNull { value ->
            val item = value as? JsonObject ?: return@mapNotNull null
            val title = item.text("title")?.let(::decodeEntities)?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val rawUrl = item.text("url") ?: return@mapNotNull null
            val url = base.resolve(rawUrl)?.takeIf { (it.scheme == "https" || (!base.isHttps && it.scheme == "http")) && it.host == base.host }
                ?: return@mapNotNull null
            val movie = "/films/" in url.encodedPath
            if (!movie && "/tvshows/" !in url.encodedPath) return@mapNotNull null
            val year = (item["extra"] as? JsonObject)?.text("date")?.let { Regex("\\b(\\d{4})\\b").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            val poster = item.text("img")?.let { Regex("tmdb\\.org/t/p/[^/]+(/[^/?#]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
            Hit(title, url, movie, year, poster)
        }
    }.getOrDefault(emptyList())

    /**
     * The search hit for the work: same kind, then its TMDB poster when the site shows one of the work's images, else
     * a title (the site's, or its address's words) at least [J1FSite.THRESHOLD] similar, the year within one when known.
     */
    internal fun pick(hits: List<Hit>, titles: List<String>, movie: Boolean, year: Int?, images: Set<String>): Hit? {
        val kind = hits.filter { it.movie == movie }
        kind.firstOrNull { it.poster != null && it.poster in images }?.let { return it }
        return kind.asSequence()
            .filter { year == null || it.year == null || abs(it.year - year) <= 1 }
            .map { hit -> hit to (J1FSite.names(hit).maxOfOrNull { name -> titles.maxOfOrNull { J1FSite.similarity(it, name) } ?: 0.0 } ?: 0.0) }
            .filter { it.second >= J1FSite.THRESHOLD }
            .maxWithOrNull(compareBy<Pair<Hit, Double>> { it.second }.thenBy { if (year != null && it.first.year == year) 1 else 0 })
            ?.first
    }

    /** The show page's link to [season] (`/saisons/<slug>-saison-<n>-…/`), on the same site. */
    internal fun seasonPage(html: String, show: HttpUrl, season: Int): HttpUrl? =
        Jsoup.parse(html, show.toString()).select("a[href*=/saisons/]").mapNotNull { show.resolve(it.attr("href")) }
            .filter { it.host == show.host }
            .firstOrNull { Regex("saison-$season(?:\\D|$)", RegexOption.IGNORE_CASE).containsMatchIn(it.encodedPath) }

    internal fun playersFromScripts(html: String, variable: String, page: HttpUrl, episode: Int? = null): List<SourceLink> {
        val pattern = Regex("(?:var|let|const)\\s+$variable\\s*=\\s*(\\[[\\s\\S]*?])\\s*;")
        val value = (decodedScripts(html) + html).asSequence().mapNotNull { script ->
            val match = pattern.find(script) ?: return@mapNotNull null
            runCatching { Json.parseToJsonElement(match.groupValues[1]) }.getOrNull() as? JsonArray
        }.firstOrNull() ?: return emptyList()
        val rows: List<JsonElement> = if (variable == "j1fEpsData") value.filter { entry ->
            episode == null || (entry as? JsonObject)?.text("num")?.trim()?.toIntOrNull() == episode
        }.flatMap { entry -> (entry as? JsonObject)?.get("servers") as? JsonArray ?: emptyList() } else value
        return rows.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val tag = row.text("source").orEmpty().lowercase()
            if (tag in DROP_SOURCES) return@mapNotNull null
            val rawUrl = row.text("url")?.let(::decodePlayerUrl) ?: return@mapNotNull null
            val url = page.resolve(rawUrl)?.takeIf { it.scheme == "https" && it.host != page.host } ?: return@mapNotNull null
            if (DROP_HOSTS.containsMatchIn(url.host)) return@mapNotNull null
            val label = row.text("label").orEmpty()
            val host = hostOf(url.toString()) ?: return@mapNotNull null
            val vostfr = label.contains("vostfr", true) && !Regex("\\bvf\\b", RegexOption.IGNORE_CASE).containsMatchIn(label)
            SourceLink(name, host, url.toString(), audioLanguageOf(if (vostfr) "VOSTFR" else "VF"), format = LinkFormat.Embed)
        }.distinctBy { it.url }
    }

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

    private fun decodedScripts(html: String): List<String> = Regex("data:text/javascript;base64,([A-Za-z0-9+/=]+)")
        .findAll(html).mapNotNull { match -> runCatching { String(Base64.getDecoder().decode(match.groupValues[1]), Charsets.UTF_8) }.getOrNull() }.toList()

    private fun decodePlayerUrl(value: String): String = if (value.startsWith("https://")) value else
        runCatching { String(Base64.getDecoder().decode(value), Charsets.UTF_8).takeIf { it.startsWith("https://") } }.getOrNull() ?: value

    private fun decodeEntities(value: String): String = Jsoup.parse("<x>$value</x>").selectFirst("x")?.text().orEmpty()

    private fun HttpUrl.root(): HttpUrl = newBuilder().encodedPath("/").query(null).fragment(null).build()

    private object J1FSite {
        const val THRESHOLD = 0.8
        private val YEAR = Regex("\\(\\s*\\d{4}\\s*\\)")
        private val SLUG_TAIL = Regex("-(?:serie-)?(?:streaming|complet)(?:-.*)?$")
        private val SLUG_SUFFIX = Regex("(?:-(?:vf|vostfr|serie|\\d{4}))+$")

        /** The hit's names: its title without a year ("DUNE : PARTIE 2 (2023)"), and its address's words ("dune-deuxieme-partie-streaming-vf-2023"). */
        fun names(hit: Hit): List<String> {
            val slug = hit.url.pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()
                .replace(SLUG_TAIL, "").replace(SLUG_SUFFIX, "").replace('-', ' ').trim()
            return listOf(hit.title.replace(YEAR, "").trim(), slug).filter(String::isNotEmpty)
        }

        fun similarity(a: String, b: String): Double {
            fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
                .replace(Regex("[^a-z0-9]+"), " ").trim()
            val left = norm(a); val right = norm(b)
            if (left.isEmpty() || right.isEmpty()) return 0.0
            val previous = IntArray(right.length + 1) { it }; val current = IntArray(right.length + 1)
            for (i in left.indices) { current[0] = i + 1; for (j in right.indices) current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + if (left[i] == right[j]) 0 else 1); current.copyInto(previous) }
            return 1.0 - previous[right.length].toDouble() / maxOf(left.length, right.length)
        }
    }

    companion object {
        /** The site's address on 2026-11-27 (the old `1jour1film1126.shop` redirects to it). */
        const val DEFAULT_SITE = "https://1jour1film1126b.shop"
        /** The site's own domains (`1jour1film1126.shop`, `1jour1film1126b.shop`…): a redirect is followed only to one of these. */
        val FAMILY = Regex("^(?:www\\.)?1jour1film[0-9]*[a-z]?\\.[a-z]{2,}$", RegexOption.IGNORE_CASE)
        const val HOME_TTL_MS = 60 * 60 * 1000L

        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"
        private val CHALLENGE = Regex("cf-chl-|just a moment|un instant, s'il vous plait|verify you are human", RegexOption.IGNORE_CASE)
        private val DROP_SOURCES = setOf("frembed", "vidsrc", "videasy")
        private val DROP_HOSTS = Regex("frembed|vidsrc|videasy|vsembed", RegexOption.IGNORE_CASE)
    }
}
