package com.sokoul.sources.wiflix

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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.text.Normalizer
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal object WiflixSite {
    data class Candidate(val title: String, val url: HttpUrl, val season: Int?, val movie: Boolean, val year: Int? = null)
    data class Player(val url: String, val language: String)

    /** A page's players, and how many of its links are protected tokens (`fx1_…`) only the site's own script can open. */
    data class Players(val players: List<Player>, val protectedTokens: Int)

    private val SEASON_IN_TITLE = Regex("\\bsaison\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val SEASON_IN_PATH = Regex("saison-(\\d+)", RegexOption.IGNORE_CASE)
    private val YEAR_IN_TITLE = Regex("\\((\\d{4})\\)")
    private val SEASON_SUFFIX = Regex("\\s*[-\u2013\u2014:]?\\s*\\bsaison\\s*\\d+.*$", RegexOption.IGNORE_CASE)

    /** The site's own search address (DLE's `do=search`, the one its page announces as its search action). */
    fun searchUrl(base: HttpUrl, title: String): HttpUrl = base.newBuilder().encodedPath("/index.php")
        .addQueryParameter("do", "search").addQueryParameter("subaction", "search").addQueryParameter("story", title).build()

    fun candidates(html: String, base: HttpUrl): List<Candidate> =
        Jsoup.parse(html, base.toString()).select("div.mov")
            .filterNot { it.parents().any { parent -> parent.id() == "no-results-rec" } }
            .mapNotNull { card ->
                val link = card.selectFirst("a.mov-t[href]") ?: return@mapNotNull null
                val url = base.resolve(link.attr("href"))?.takeIf { it.host == base.host } ?: return@mapNotNull null
                val title = link.text().trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
                val path = url.encodedPath.lowercase()
                val season = SEASON_IN_TITLE.find(title)?.groupValues?.get(1)?.toIntOrNull()
                    ?: SEASON_IN_PATH.find(path)?.groupValues?.get(1)?.toIntOrNull()
                val movie = "serie" !in path && "saison" !in path && season == null
                Candidate(title, url, season, movie, yearOf(card, title))
            }

    private fun yearOf(card: Element, title: String): Int? =
        YEAR_IN_TITLE.find(title)?.groupValues?.get(1)?.toIntOrNull()
            ?: card.select("li").firstOrNull { it.selectFirst(".ml-label")?.text()?.contains("sortie", true) == true }
                ?.selectFirst(".ml-desc")?.text()?.let { Regex("\\b(\\d{4})\\b").find(it)?.groupValues?.get(1)?.toIntOrNull() }

    /** The candidate's title without its season or year ("Tulsa King – Saison 4" -> "Tulsa King"). */
    fun bareTitle(title: String): String = title.replace(SEASON_SUFFIX, "").replace(YEAR_IN_TITLE, "").trim()

    /**
     * The best candidate for the work: same kind, same season for a series, a film's year within one year when both
     * are known, and a title at least [threshold] similar to one of [titles].
     */
    fun pick(candidates: List<Candidate>, titles: List<String>, movie: Boolean, season: Int?, year: Int?, threshold: Double = 0.85): Candidate? =
        candidates.asSequence()
            .filter { it.movie == movie }
            .filter { movie || it.season == null || it.season == season }
            .filter { !movie || year == null || it.year == null || abs(it.year - year) <= 1 }
            .map { candidate -> candidate to (titles.maxOfOrNull { similarity(it, bareTitle(candidate.title)) } ?: 0.0) }
            .filter { it.second >= threshold }
            .maxWithOrNull(compareBy<Pair<Candidate, Double>> { it.second }.thenBy { if (year != null && it.first.year == year) 1 else 0 })
            ?.first

    fun streamUrl(data: String): String? = runCatching {
        val decoded = String(Base64.getDecoder().decode(data), Charsets.UTF_8)
        val rot13 = decoded.map { c ->
            when (c) {
                in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
                in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
                else -> c
            }
        }.joinToString("")
        rot13.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    }.getOrNull()

    fun players(html: String, movie: Boolean, episode: Int? = null): Players {
        val doc = Jsoup.parse(html)
        val episodes = doc.select("div[class*=ep][class*=vf], div[class*=ep][class*=vs]")
        val blocks = if (movie || episodes.isEmpty()) doc.select(".tabs-sel, .vostfr-links") else episodes.filter { block ->
            episode == null || Regex("(?:^|\\s)ep$episode(?:vf|vs)(?:\\s|$)", RegexOption.IGNORE_CASE).containsMatchIn(block.className())
        }
        var protectedTokens = 0
        val players = blocks.flatMap { it.select("a[data-v], a[onclick]") }.distinct().mapNotNull { link ->
            val data = link.attr("data-v").trim()
            val clicked = Regex("""loadVideo\(['"]([^'"]+)""").find(link.attr("onclick"))?.groupValues?.get(1).orEmpty()
            if (data.startsWith(TOKEN_PREFIX) || clicked.startsWith(TOKEN_PREFIX)) {
                protectedTokens++
                return@mapNotNull null
            }
            val raw = data.takeIf(String::isNotEmpty)?.let { if (it.startsWith("https://")) it else streamUrl(it) }
                ?: clicked.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            val url = raw?.takeIf { "up4fun.top" !in it && "up4stream" !in it } ?: return@mapNotNull null
            runCatching { java.net.URI(url).host }.getOrNull() ?: return@mapNotNull null
            Player(url, language(link, movie))
        }.distinctBy { it.url }
        return Players(players, protectedTokens)
    }

    private fun language(link: Element, movie: Boolean): String {
        val label = link.selectFirst("span")?.text().orEmpty()
        if (label.contains("vost", true)) return "VOSTFR"
        if (link.parents().any { it.hasClass("vostfr-links") }) return "VOSTFR"
        if (!movie) {
            val parentClass = link.parents().firstOrNull { it.className().contains("ep") }?.className().orEmpty()
            if (Regex("vs", RegexOption.IGNORE_CASE).containsMatchIn(parentClass)) return "VOSTFR"
        }
        return "VF"
    }

    fun similarity(left: String, right: String): Double {
        fun normalized(value: String) = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
        val a = normalized(left)
        val b = normalized(right)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val previous = IntArray(b.length + 1) { it }
        val current = IntArray(b.length + 1)
        for (i in a.indices) {
            current[0] = i + 1
            for (j in b.indices) current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
            current.copyInto(previous)
        }
        return 1.0 - previous[b.length].toDouble() / maxOf(a.length, b.length)
    }

    /** Player links the site now resolves only through its own protected script endpoint. */
    const val TOKEN_PREFIX = "fx1_"
}

/**
 * Wiflix (Flemmix) films and episodes through the site's own search page and player pages.
 *
 * The site rotates domains: the configured address is tried first, then the [mirrors]. An address that redirects is
 * followed only to an https address of the same site ([family], e.g. `flemmix.rip` -> `flemmix.co`); a redirect to
 * another site (the `neufneuf.space` "secure access" interstitial) is refused, and when no address answers as the site
 * the search is [SourceResult.HOST_CHANGED]. The address found is kept for [BASE_TTL_MS].
 *
 * Seen 2026-11-27: the search answers `Bot shield active.` without a script-set cookie, and the players are `fx1_`
 * tokens opened only by the site's script (an obfuscated key and a bot flag). Neither is worked around: both are
 * reported as [SourceResult.BLOCKED].
 */
class Wiflix(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    site: String = DEFAULT_SITE,
    mirrors: List<String> = if (site == DEFAULT_SITE) KNOWN_SITES else emptyList(),
    private val family: Regex = FAMILY,
    private val now: () -> Long = System::currentTimeMillis,
) : WebSource {
    override val name = "Wiflix"
    private val client = http.newBuilder().callTimeout(15, TimeUnit.SECONDS).followRedirects(true).build()
    private val starts: List<HttpUrl> = (listOf(site) + mirrors).mapNotNull { it.toHttpUrlOrNull()?.root() }.distinct()
        .also { require(it.isNotEmpty()) { "Invalid Wiflix site" } }

    @Volatile private var current: Pair<HttpUrl, Long>? = null

    override suspend fun find(query: SourceQuery): SourceResult = traced {
        val kind = if (query.movie) "movie" else "tv"
        val season = if (query.movie) null else query.season ?: return@traced null
        val episode = if (query.movie) null else query.episode ?: return@traced null
        val details = tmdb(kind, query.tmdbId, "fr-FR") ?: tmdb(kind, query.tmdbId, "en-US")
            ?: return@traced null
        val titles = listOfNotNull(details.title, details.originalTitle).map(String::trim).filter(String::isNotEmpty).distinct()
        if (titles.isEmpty()) return@traced null
        val base = currentBase() ?: return@traced null
        var selected: HttpUrl? = null
        for (title in titles) {
            val html = page(WiflixSite.searchUrl(base, title), base) ?: continue
            selected = WiflixSite.pick(WiflixSite.candidates(html, base), titles, query.movie, season, details.year)?.url
            if (selected != null) break
        }
        val work = selected ?: return@traced null
        val html = page(work, base) ?: return@traced null
        val found = WiflixSite.players(html, query.movie, episode)
        // Only protected tokens: the work is there but its players cannot be opened without the site's script.
        if (found.players.isEmpty() && found.protectedTokens > 0) siteTrace()?.note(SourceResult.BLOCKED)
        found.players.mapNotNull { player ->
            val host = hostOf(player.url) ?: return@mapNotNull null
            SourceLink(name, host, player.url, audioLanguageOf(player.language), format = LinkFormat.Embed)
        }
    }

    /** The site's current address: the kept one while fresh, else the first configured or known address that answers. */
    private suspend fun currentBase(): HttpUrl? {
        current?.let { (url, at) -> if (now() - at < BASE_TTL_MS) return url }
        var moved = false
        for (start in starts) {
            val landing = fetch(start, start) ?: continue
            val root = landing.url.root()
            if (root.host == start.host || sameSite(root, start)) {
                current = root to now()
                return root
            }
            moved = true
        }
        if (moved) siteTrace()?.note(SourceResult.HOST_CHANGED)
        return null
    }

    private fun sameSite(target: HttpUrl, start: HttpUrl): Boolean =
        (target.scheme == "https" || target.scheme == start.scheme) && target.username.isEmpty() && target.password.isEmpty() &&
            family.containsMatchIn(target.host)

    /** A page of the site at [base]; a redirect to another site is [SourceResult.HOST_CHANGED] (and the address is looked up again). */
    private suspend fun page(url: HttpUrl, referer: HttpUrl): String? {
        val answer = fetch(url, referer) ?: return null
        if (answer.url.host != url.host && !sameSite(answer.url, url)) {
            current = null
            siteTrace()?.note(SourceResult.HOST_CHANGED)
            return null
        }
        return answer.body
    }

    private class Answer(val url: HttpUrl, val body: String)

    private suspend fun fetch(url: HttpUrl, referer: HttpUrl): Answer? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Referer", referer.toString()).build()
            client.newCall(request).execute().use { response ->
                val trace = siteTrace()
                val body = response.body?.string()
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

    private fun HttpUrl.root(): HttpUrl = newBuilder().encodedPath("/").query(null).fragment(null).build()

    companion object {
        /** The site's address on 2026-11-27 (`flemmix.rip` now sends to an interstitial on another domain). */
        const val DEFAULT_SITE = "https://flemmix.co"
        /** Earlier addresses, tried when the current one does not answer as the site. */
        val KNOWN_SITES = listOf("https://flemmix.co", "https://flemmix.rip")
        /** The site's own domains: a redirect is followed only to one of these. */
        val FAMILY = Regex("(?:^|\\.)flemmix\\.[a-z]{2,}$", RegexOption.IGNORE_CASE)
        const val BASE_TTL_MS = 60 * 60 * 1000L

        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"
        private val CHALLENGE = Regex("cf-chl-|just a moment|un instant, s'il vous plait|bot shield active", RegexOption.IGNORE_CASE)
    }
}
