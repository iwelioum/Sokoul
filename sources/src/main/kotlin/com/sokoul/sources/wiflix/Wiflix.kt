package com.sokoul.sources.wiflix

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
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Wiflix/Flemmix read the way the Sokoul server reads it: DLE search, then the page's players decoded from
 * base64+ROT13 (`data-v`) or `loadVideo('…')`, split by VF/VOSTFR episode divs.
 */
class Wiflix(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    private val site: String = "https://flemmix.rip",
    private val now: () -> Long = System::currentTimeMillis,
    dns: okhttp3.Dns = CatalogueDns(http),
) : WebSource {
    override val name = "Wiflix"
    private val client = http.newBuilder().dns(dns).callTimeout(20, TimeUnit.SECONDS).followRedirects(true).build()
    private val pages = ConcurrentHashMap<String, Pair<Long, String>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        val movie = query.movie
        val season = if (movie) null else query.season ?: return null
        val episode = if (movie) null else query.episode ?: return null
        val fr = tmdb("tv".takeUnless { movie } ?: "movie", query.tmdbId, "fr-FR")
        val title = fr?.title ?: fr?.originalTitle ?: return null
        val pageUrl = page(title, movie, season) ?: return null
        return extractPlayers(pageUrl, movie, episode)
    }

    private suspend fun page(title: String, movie: Boolean, season: Int?): String? {
        val key = "$title:$movie:${season ?: 0}"
        pages[key]?.takeIf { it.first > now() }?.let { return it.second.ifEmpty { null } }
        val query = if (!movie && season != null) "$title Saison $season" else title
        val url = search(query, !movie) ?: run {
            pages[key] = (now() + HOUR_MS) to ""
            return null
        }
        pages[key] = (now() + DAY_MS) to url
        return url
    }

    private suspend fun search(query: String, isSeries: Boolean): String? {
        val html = post(query) ?: return null
        if (CHALLENGE.containsMatchIn(html)) return null
        val doc = Jsoup.parse(html, site)
        val blocks = doc.select("div.mov").not("#no-results-rec .mov")
        if (blocks.isEmpty()) return null
        val cleanSearch = normalize(query)
        var best: String? = null
        var bestSim = 0.0
        for (block in blocks) {
            val link = block.selectFirst("a.mov-t") ?: continue
            val href = link.absUrl("href").ifEmpty { continue }
            val resultTitle = link.text().trim()
            if (resultTitle.length < 2) continue
            val resultIsSeries = "/serie-" in href || "saison" in resultTitle.lowercase()
            if (isSeries != resultIsSeries) continue
            val cleaned = normalize(resultTitle.replace(Regex("\\s+saison\\s+\\d+.*$", RegexOption.IGNORE_CASE), "").trim())
            val sim = levenshteinSimilarity(cleaned, cleanSearch)
            if (sim > bestSim && sim >= 0.5) { bestSim = sim; best = href }
        }
        return best
    }

    private suspend fun extractPlayers(pageUrl: String, movie: Boolean, episode: Int?): List<SourceLink>? {
        val html = get(pageUrl) ?: return null
        val doc = Jsoup.parse(html, pageUrl)
        val links = mutableListOf<SourceLink>()

        val episodeDivs = doc.select("div[class*=ep][class*=vf], div[class*=ep][class*=vs]")
        if (episodeDivs.isNotEmpty()) {
            for (div in episodeDivs) {
                val cls = div.attr("class")
                val match = Regex("ep(\\d+)(vf|vs)").find(cls) ?: continue
                val epNum = match.groupValues[1].toIntOrNull() ?: continue
                if (episode != null && epNum != episode) continue
                val type = if (match.groupValues[2] == "vf") "VF" else "VOSTFR"
                for (a in div.select("a[data-v], a[onclick]")) {
                    val url = linkUrl(a) ?: continue
                    if (SKIP_HOSTS.containsMatchIn(url)) continue
                    val processed = processUrl(url, a.selectFirst("span")?.text()?.trim().orEmpty())
                    links += SourceLink(name, hostOf(processed) ?: name, processed, audioLanguageOf(type), null, LinkFormat.Embed)
                }
            }
        } else {
            for (a in doc.select(".tabs-sel a[data-v], .tabs-sel a[onclick]")) {
                val url = linkUrl(a) ?: continue
                if (SKIP_HOSTS.containsMatchIn(url)) continue
                val label = a.selectFirst("span")?.text()?.trim().orEmpty()
                val type = if ("vostfr" in label.lowercase()) "VOSTFR" else "VF"
                val processed = processUrl(url, label)
                links += SourceLink(name, hostOf(processed) ?: name, processed, audioLanguageOf(type), null, LinkFormat.Embed)
            }
        }
        return links.takeIf { it.isNotEmpty() }
    }

    private fun linkUrl(a: Element): String? {
        decodeStream(a.attr("data-v"))?.let { return it }
        return Regex("loadVideo\\('([^']+)'\\)").find(a.attr("onclick"))?.groupValues?.get(1)
    }

    private fun decodeStream(value: String): String? {
        if (value.isBlank()) return null
        if (Regex("^(https?:)?//", RegexOption.IGNORE_CASE).containsMatchIn(value)) return value
        return try {
            val decoded = String(java.util.Base64.getDecoder().decode(value)).replace(Regex("[a-zA-Z]")) { m ->
                val c = m.value[0]
                val base = if (c <= 'Z') 65 else 97
                ((c.code - base + 13) % 26 + base).toChar().toString()
            }
            decoded.takeIf { it.startsWith("http") }
        } catch (_: Exception) { null }
    }

    private fun processUrl(url: String, label: String): String {
        if ("tipfly.xyz" in url) {
            val m = Regex("tipfly\\.xyz/em-?\\d+-(.+)").find(url)
            if (m != null) return "https://oneupload.net/embed-${m.groupValues[1]}.html"
        }
        if (label.equals("voe", ignoreCase = true) || "jilliandescribecompany.com" in url) {
            return url.replace(Regex("^https?://[^/]+"), "https://voe.sx")
        }
        return url
    }

    private suspend fun post(query: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = site.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(
                    Request.Builder().url(u).header("User-Agent", USER_AGENT).header("Referer", "$site/")
                        .post(FormBody.Builder().add("do", "search").add("subaction", "search").add("story", query).build()).build()
                ).execute().use { r ->
                    trace?.answer(u, r)
                    if (r.isSuccessful) r.body?.string() else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private suspend fun get(url: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(Request.Builder().url(u).header("User-Agent", USER_AGENT).header("Referer", "$site/").build())
                    .execute().use { r -> trace?.answer(u, r); if (r.isSuccessful) r.body?.string() else null }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private companion object {
        const val HOUR_MS = 60 * 60_000L
        const val DAY_MS = 24 * HOUR_MS
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        val CHALLENGE = Regex("cf-chl-|just a moment|Un instant, s'il vous plait", RegexOption.IGNORE_CASE)
        val SKIP_HOSTS = Regex("up4fun\\.top|up4stream", RegexOption.IGNORE_CASE)

        fun normalize(str: String): String = Normalizer.normalize(str.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "")
            .replace(Regex("[^\\w\\s]"), " ").replace(Regex("\\s+"), " ").trim()

        fun levenshteinSimilarity(s1: String, s2: String): Double {
            if (s1 == s2) return 1.0
            if (s1.isEmpty() || s2.isEmpty()) return 0.0
            val dp = Array(s2.length + 1) { IntArray(s1.length + 1) }
            for (i in 0..s2.length) dp[i][0] = i
            for (j in 0..s1.length) dp[0][j] = j
            for (i in 1..s2.length) for (j in 1..s1.length) {
                dp[i][j] = if (s2[i - 1] == s1[j - 1]) dp[i - 1][j - 1]
                else minOf(dp[i - 1][j - 1], dp[i][j - 1], dp[i - 1][j]) + 1
            }
            val max = maxOf(s1.length, s2.length)
            return if (max == 0) 1.0 else (max - dp[s2.length][s1.length]).toDouble() / max
        }
    }
}
