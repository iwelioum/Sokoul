package com.sokoul.sources.j1f

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.CatalogueDns
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.hostOf
import com.sokoul.sources.siteTrace
import com.sokoul.sources.traced
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.text.Normalizer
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
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val DROP_SOURCES = setOf("frembed", "vidsrc", "videasy")
    private val DROP_HOST_RE = Regex("vsembed|videasy|frembed|vidsrc", RegexOption.IGNORE_CASE)
    private val HIDE_HOST_RE = Regex("ezplayer|uns\\.bio|bysezoxexe\\.com", RegexOption.IGNORE_CASE)

    @Volatile private var cachedBase: String? = null
    @Volatile private var cachedBaseAt = 0L
    @Volatile private var cachedNonce: String? = null
    @Volatile private var cachedNonceAt = 0L
    private val SEED_NONCE = "286f6fae56"
    private val pages = ConcurrentHashMap<String, Pair<Long, List<SourceLink>>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        val cacheKey = "${query.kind}:${query.tmdbId}:${query.season ?: 0}:${query.episode ?: 0}"
        pages[cacheKey]?.let { (ts, links) -> if (ts > System.currentTimeMillis()) return links.ifEmpty { null } }

        val fr = tmdb(if (query.movie) "movie" else "tv", query.tmdbId, "fr-FR")
        val titles = listOfNotNull(fr?.title, fr?.originalTitle).distinct()
        if (titles.isEmpty()) return null

        val base = resolveBase() ?: return null
        val result = if (query.movie) fetchMovie(base, titles) else fetchSeries(base, query, titles)
        pages[cacheKey] = (System.currentTimeMillis() + CACHE_TTL) to result.orEmpty()
        return result
    }

    private suspend fun fetchMovie(base: String, titles: List<String>): List<SourceLink>? {
        val hit = findPage(base, titles, "movie") ?: return null
        val body = get(hit) ?: return null
        val srv = extractJsArray(body, "J1F_SRV") ?: return null
        return linksFromServers(srv)
    }

    private suspend fun fetchSeries(base: String, query: SourceQuery, titles: List<String>): List<SourceLink>? {
        val season = query.season ?: return null
        val episode = query.episode ?: return null
        val hit = findPage(base, titles, "tv") ?: return null
        val showBody = get(hit) ?: return null
        val doc = Jsoup.parse(showBody, hit)
        val seasonUrl = doc.select("a[href*=/saisons/]").firstOrNull { a ->
            Regex("saison-(\\d+)", RegexOption.IGNORE_CASE).find(a.attr("href"))?.groupValues?.get(1)?.toIntOrNull() == season
        }?.absUrl("href") ?: return null
        val seasonBody = get(seasonUrl) ?: return null
        val eps = extractJsArray(seasonBody, "j1fEpsData") ?: return null
        for (ep in eps) {
            val obj = ep as? JsonObject ?: continue
            val num = obj["num"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: continue
            if (num != episode) continue
            val servers = obj["servers"] as? JsonArray ?: continue
            val links = linksFromServers(servers)
            if (links.isNotEmpty()) return links
        }
        return null
    }

    private fun linksFromServers(servers: JsonArray): List<SourceLink> {
        val links = mutableListOf<SourceLink>()
        for (s in servers) {
            val obj = s as? JsonObject ?: continue
            val rawUrl = obj["url"]?.jsonPrimitive?.contentOrNull ?: continue
            val url = decodeUrl(rawUrl) ?: continue
            val source = obj["source"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: ""
            if (source in DROP_SOURCES) continue
            if (DROP_HOST_RE.containsMatchIn(url)) continue
            if (HIDE_HOST_RE.containsMatchIn(url)) continue
            val label = obj["label"]?.jsonPrimitive?.contentOrNull ?: ""
            val lang = audioLanguageOf(label)
            links += SourceLink(name, hostOf(url) ?: name, url, lang, null, LinkFormat.Embed)
        }
        return links
    }

    private suspend fun findPage(base: String, titles: List<String>, mediaType: String): String? {
        for (title in titles) {
            val results = searchJ1F(base, title)
            val hit = pickBest(results, mediaType, titles)
            if (hit != null) return hit
        }
        return null
    }

    private data class SearchResult(val url: String, val slug: String, val type: String, val year: Int?, val title: String)

    private suspend fun searchJ1F(base: String, query: String, retried: Boolean = false): List<SearchResult> {
        val nonce = resolveNonce(base, retried)
        val url = "$base/wp-json/dooplay/search/?keyword=${java.net.URLEncoder.encode(query, "UTF-8")}&nonce=$nonce"
        val body = get(url) ?: return emptyList()
        val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull()
        if (parsed is JsonObject && parsed["error"]?.jsonPrimitive?.contentOrNull == "no_verify_nonce" && !retried) {
            return searchJ1F(base, query, true)
        }
        if (parsed !is JsonObject) return emptyList()
        if (parsed["error"] != null) return emptyList()
        val results = mutableListOf<SearchResult>()
        for ((_, v) in parsed) {
            val item = v as? JsonObject ?: continue
            val href = item["url"]?.jsonPrimitive?.contentOrNull ?: continue
            val m = Regex("/(films|tvshows)/([^/\"?#]+)/?").find(href) ?: continue
            val slug = m.groupValues[2]
            val extraYear = item["extra"]?.jsonObject?.get("date")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            val yearFromSlug = Regex("-(\\d{4})(?:[-/]|$)").find(slug)?.groupValues?.get(1)?.toIntOrNull()
            val title = Jsoup.parse(item["title"]?.jsonPrimitive?.contentOrNull ?: "").text()
            results += SearchResult(href.substringBefore('#'), slug, if (m.groupValues[1] == "films") "movie" else "tv", extraYear ?: yearFromSlug, title)
        }
        return results
    }

    private fun pickBest(results: List<SearchResult>, mediaType: String, titles: List<String>): String? {
        var best: SearchResult? = null; var bestScore = 0.0
        for (r in results.filter { it.type == mediaType }) {
            val slugTitle = r.slug.replace(Regex("-(streaming|vf|vostfr|hd|fhd|complete|netflix|serie|saison|film|episode|\\d{4}|[a-z]\\d+)", RegexOption.IGNORE_CASE), " ").replace('-', ' ').trim()
            var score = 0.0
            for (t in titles) for (c in listOf(r.title, slugTitle)) score = maxOf(score, similarity(t, c))
            if (score > bestScore) { bestScore = score; best = r }
        }
        return if (bestScore >= 0.7) best?.url else null
    }

    private suspend fun resolveBase(): String? = withContext(Dispatchers.IO) {
        cachedBase?.let { if (System.currentTimeMillis() - cachedBaseAt < BASE_TTL_MS) return@withContext it }
        val body = get(goUrl) ?: return@withContext cachedBase
        val m = Regex("TARGET_URL\\s*=\\s*\"([^\"]+)\"").find(body) ?: return@withContext cachedBase
        val base = m.groupValues[1].replace("\\/", "/").trimEnd('/')
        cachedBase = base; cachedBaseAt = System.currentTimeMillis()
        base
    }

    private suspend fun resolveNonce(base: String, force: Boolean = false): String = withContext(Dispatchers.IO) {
        if (!force && cachedNonce != null && System.currentTimeMillis() - cachedNonceAt < BASE_TTL_MS) return@withContext cachedNonce!!
        val body = get("$base/") ?: return@withContext (cachedNonce ?: SEED_NONCE)
        for (js in decodeDataScripts(body)) {
            if (!js.contains("dooplay/search")) continue
            val m = Regex("\"nonce\"\\s*:\\s*\"([A-Za-z0-9]+)\"").find(js)
            if (m != null) { cachedNonce = m.groupValues[1]; cachedNonceAt = System.currentTimeMillis(); return@withContext cachedNonce!! }
        }
        cachedNonce ?: SEED_NONCE
    }

    private fun decodeDataScripts(html: String): List<String> {
        val out = mutableListOf<String>()
        val re = Regex("data:text/javascript;base64,([A-Za-z0-9+/=]+)")
        for (m in re.findAll(html)) {
            runCatching { out += String(java.util.Base64.getDecoder().decode(m.groupValues[1])) }
        }
        return out
    }

    private fun extractJsArray(html: String, varName: String): JsonArray? {
        val re = Regex("(?:var|let|const)\\s+$varName\\s*=\\s*(\\[[\\s\\S]*?\\])\\s*;")
        for (js in decodeDataScripts(html)) {
            val m = re.find(js) ?: continue
            return runCatching { json.parseToJsonElement(m.groupValues[1]) as? JsonArray }.getOrNull()
        }
        return null
    }

    private fun decodeUrl(u: String?): String? {
        if (u == null) return null
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(u)) return u
        return runCatching { String(java.util.Base64.getDecoder().decode(u)) }.getOrNull()?.takeIf { it.startsWith("http") } ?: u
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

    private fun similarity(a: String, b: String): Double {
        val s1 = normalize(a); val s2 = normalize(b)
        if (s1 == s2) return 1.0
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        val dp = Array(s2.length + 1) { IntArray(s1.length + 1) }
        for (i in 0..s2.length) dp[i][0] = i
        for (j in 0..s1.length) dp[0][j] = j
        for (i in 1..s2.length) for (j in 1..s1.length) {
            dp[i][j] = if (s2[i - 1] == s1[j - 1]) dp[i - 1][j - 1] else minOf(dp[i - 1][j - 1], dp[i][j - 1], dp[i - 1][j]) + 1
        }
        val max = maxOf(s1.length, s2.length)
        return if (max == 0) 1.0 else (max - dp[s2.length][s1.length]).toDouble() / max
    }

    private fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "").replace(Regex("[^\\w\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    private companion object {
        const val BASE_TTL_MS = 6 * 60 * 60_000L
        const val CACHE_TTL = 40 * 60_000L
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
