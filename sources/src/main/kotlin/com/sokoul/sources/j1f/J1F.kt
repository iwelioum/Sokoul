package com.sokoul.sources.j1f

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.CatalogueDns
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.siteTrace
import com.sokoul.sources.traced
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 1jour1film (Dooplay/WordPress) read by the app: resolve base domain → search via WP REST (nonce) → scrape page
 * for base64-encoded player data (J1F_SRV for movies, j1fEpsData for series) → split VF/VOSTFR.
 */
class J1F(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    private val goUrl: String = "https://1jour1film2026.site/go/",
    dns: okhttp3.Dns = CatalogueDns(http),
) : WebSource {
    override val name = "J1F"
    private val client = http.newBuilder().dns(dns).callTimeout(20, TimeUnit.SECONDS).followRedirects(true).build()

    @Volatile private var cachedBase: String? = null
    @Volatile private var cachedBaseAt = 0L
    @Volatile private var cachedNonce: String? = null
    @Volatile private var cachedNonceAt = 0L
    private val pages = ConcurrentHashMap<String, Pair<Long, List<SourceLink>>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        if (!query.movie && (query.season == null || query.episode == null)) return null
        val cacheKey = "${query.kind}:${query.tmdbId}:${query.season ?: 0}:${query.episode ?: 0}"
        pages[cacheKey]?.let { (ts, links) -> if (ts > System.currentTimeMillis()) return links.ifEmpty { null } }

        val fr = tmdb(if (query.movie) "movie" else "tv", query.tmdbId, "fr-FR")
        val titles = listOfNotNull(fr?.title, fr?.originalTitle).map(String::trim).filter(String::isNotEmpty).distinct()
        if (titles.isEmpty()) return null

        val base = resolveBase() ?: return null
        val result = (if (query.movie) fetchMovie(base, titles) else fetchSeries(base, query.season!!, query.episode!!, titles))?.ifEmpty { null }
        if (result != null || siteTrace()?.failure == null) pages[cacheKey] = (System.currentTimeMillis() + CACHE_TTL) to result.orEmpty()
        return result
    }

    private suspend fun fetchMovie(base: String, titles: List<String>): List<SourceLink>? {
        val hit = findPage(base, titles, "movie") ?: return null
        return J1FSite.movieLinks(name, get(hit) ?: return null)
    }

    private suspend fun fetchSeries(base: String, season: Int, episode: Int, titles: List<String>): List<SourceLink>? {
        val hit = findPage(base, titles, "tv") ?: return null
        val seasonUrl = J1FSite.seasonUrl(get(hit) ?: return null, hit, season) ?: return null
        return J1FSite.episodeLinks(name, get(seasonUrl) ?: return null, episode)
    }

    private suspend fun findPage(base: String, titles: List<String>, mediaType: String): String? {
        for (title in titles.take(MAX_QUERIES)) {
            J1FSite.pickBest(search(base, title), mediaType, titles)?.let { return it }
        }
        return null
    }

    private suspend fun search(base: String, query: String, retried: Boolean = false): List<J1FSite.SearchResult> {
        val nonce = resolveNonce(base, retried)
        val url = "$base/wp-json/dooplay/search/?keyword=${java.net.URLEncoder.encode(query, "UTF-8")}&nonce=$nonce"
        val body = get(url) ?: return emptyList()
        if (J1FSite.staleNonce(body) && !retried) return search(base, query, true)
        return J1FSite.searchResults(body)
    }

    private suspend fun resolveBase(): String? {
        cachedBase?.let { if (System.currentTimeMillis() - cachedBaseAt < BASE_TTL_MS) return it }
        val base = get(goUrl)?.let(J1FSite::targetBase) ?: return cachedBase
        cachedBase = base; cachedBaseAt = System.currentTimeMillis()
        return base
    }

    private suspend fun resolveNonce(base: String, force: Boolean = false): String {
        val known = cachedNonce
        if (!force && known != null && System.currentTimeMillis() - cachedNonceAt < BASE_TTL_MS) return known
        val nonce = get("$base/")?.let(J1FSite::nonce) ?: return known ?: J1FSite.SEED_NONCE
        cachedNonce = nonce; cachedNonceAt = System.currentTimeMillis()
        return nonce
    }

    private suspend fun get(url: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(Request.Builder().url(u).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                    trace?.answer(u, r)
                    if (r.isSuccessful) r.body?.string() else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private companion object {
        const val MAX_QUERIES = 3
        const val BASE_TTL_MS = 6 * 60 * 60_000L
        const val CACHE_TTL = 40 * 60_000L
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
