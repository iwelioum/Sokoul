package com.sokoul.sources.j1f

import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.hostOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import java.text.Normalizer

/** 1jour1film (Dooplay) pages and answers read without the network. */
internal object J1FSite {
    data class SearchResult(val url: String, val slug: String, val type: String, val year: Int?, val title: String)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val DROP_SOURCES = setOf("frembed", "vidsrc", "videasy")
    private val DROP_HOST_RE = Regex("vsembed|videasy|frembed|vidsrc", RegexOption.IGNORE_CASE)
    private val HIDE_HOST_RE = Regex("ezplayer|uns\\.bio|bysezoxexe\\.com", RegexOption.IGNORE_CASE)
    const val SEED_NONCE = "286f6fae56"

    /** The site of the day the `/go/` page points to (`TARGET_URL = "…"`), without its trailing slash. */
    fun targetBase(goBody: String): String? =
        Regex("TARGET_URL\\s*=\\s*\"([^\"]+)\"").find(goBody)?.groupValues?.get(1)
            ?.replace("\\/", "/")?.trimEnd('/')?.takeIf { it.startsWith("http") }

    /** The search nonce inlined in the home page's base64 scripts. */
    fun nonce(homeBody: String): String? = decodeDataScripts(homeBody).firstNotNullOfOrNull { js ->
        if ("dooplay/search" !in js) null else Regex("\"nonce\"\\s*:\\s*\"([A-Za-z0-9]+)\"").find(js)?.groupValues?.get(1)
    }

    /** True when the search answer says the nonce went stale. */
    fun staleNonce(body: String): Boolean =
        text((runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject)?.get("error")) == "no_verify_nonce"

    /** The search answer's films and series, by slug, kind and year. */
    fun searchResults(body: String): List<SearchResult> {
        val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyList()
        if (parsed["error"] != null) return emptyList()
        return parsed.values.mapNotNull { v ->
            val item = v as? JsonObject ?: return@mapNotNull null
            val href = text(item["url"]) ?: return@mapNotNull null
            val m = Regex("/(films|tvshows)/([^/\"?#]+)/?").find(href) ?: return@mapNotNull null
            val slug = m.groupValues[2]
            val extraYear = text((item["extra"] as? JsonObject)?.get("date"))?.take(4)?.toIntOrNull()
            val yearFromSlug = Regex("-(\\d{4})(?:[-/]|$)").find(slug)?.groupValues?.get(1)?.toIntOrNull()
            val title = Jsoup.parse(text(item["title"]).orEmpty()).text()
            SearchResult(href.substringBefore('#'), slug, if (m.groupValues[1] == "films") "movie" else "tv", extraYear ?: yearFromSlug, title)
        }
    }

    /** The result of [mediaType] whose title or slug is closest to one of [titles], 0.7 alike at least. */
    fun pickBest(results: List<SearchResult>, mediaType: String, titles: List<String>): String? {
        var best: SearchResult? = null
        var bestScore = 0.0
        for (r in results.filter { it.type == mediaType }) {
            val slugTitle = r.slug.replace(Regex("-(streaming|vf|vostfr|hd|fhd|complete|netflix|serie|saison|film|episode|\\d{4}|[a-z]\\d+)", RegexOption.IGNORE_CASE), " ").replace('-', ' ').trim()
            var score = 0.0
            for (t in titles) for (c in listOf(r.title, slugTitle)) score = maxOf(score, similarity(t, c))
            if (score > bestScore) { bestScore = score; best = r }
        }
        return if (bestScore >= 0.7) best?.url else null
    }

    /** The show page's link to season [season] (`…/saisons/…-saison-N/`). */
    fun seasonUrl(showHtml: String, showUrl: String, season: Int): String? =
        Jsoup.parse(showHtml, showUrl).select("a[href*=/saisons/]").firstOrNull { a ->
            Regex("saison-(\\d+)", RegexOption.IGNORE_CASE).find(a.attr("href"))?.groupValues?.get(1)?.toIntOrNull() == season
        }?.absUrl("href")?.ifEmpty { null }

    /** A film page's players (`J1F_SRV`). */
    fun movieLinks(source: String, html: String): List<SourceLink> =
        extractJsArray(html, "J1F_SRV")?.let { linksFromServers(source, it) }.orEmpty()

    /** A season page's players for [episode] (`j1fEpsData[].num`). */
    fun episodeLinks(source: String, html: String, episode: Int): List<SourceLink> {
        val eps = extractJsArray(html, "j1fEpsData") ?: return emptyList()
        for (ep in eps) {
            val obj = ep as? JsonObject ?: continue
            if (text(obj["num"])?.toIntOrNull() != episode) continue
            val links = (obj["servers"] as? JsonArray)?.let { linksFromServers(source, it) }.orEmpty()
            if (links.isNotEmpty()) return links
        }
        return emptyList()
    }

    /** Each server's player, VF/VOSTFR by its label; the hosts that never play here are left out. */
    fun linksFromServers(source: String, servers: JsonArray): List<SourceLink> = servers.mapNotNull { s ->
        val obj = s as? JsonObject ?: return@mapNotNull null
        val url = decodeUrl(text(obj["url"])) ?: return@mapNotNull null
        val server = text(obj["source"])?.lowercase().orEmpty()
        if (server in DROP_SOURCES || DROP_HOST_RE.containsMatchIn(url) || HIDE_HOST_RE.containsMatchIn(url)) return@mapNotNull null
        SourceLink(source, hostOf(url) ?: source, url, audioLanguageOf(text(obj["label"]).orEmpty()), null, LinkFormat.Embed)
    }.distinctBy { it.url }

    fun decodeDataScripts(html: String): List<String> =
        Regex("data:text/javascript;base64,([A-Za-z0-9+/=]+)").findAll(html).mapNotNull {
            runCatching { String(java.util.Base64.getDecoder().decode(it.groupValues[1])) }.getOrNull()
        }.toList()

    fun extractJsArray(html: String, varName: String): JsonArray? {
        val re = Regex("(?:var|let|const)\\s+$varName\\s*=\\s*(\\[[\\s\\S]*?\\])\\s*;")
        for (js in decodeDataScripts(html) + html) {
            val m = re.find(js) ?: continue
            runCatching { json.parseToJsonElement(m.groupValues[1]) as? JsonArray }.getOrNull()?.let { return it }
        }
        return null
    }

    /** A server address in clear or base64; anything that is not http(s) once decoded is dropped. */
    fun decodeUrl(u: String?): String? {
        val v = u?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(v)) return v
        if (v.startsWith("//")) return "https:$v"
        return runCatching { String(java.util.Base64.getDecoder().decode(v)).trim() }.getOrNull()?.takeIf { it.startsWith("http") }
    }

    fun similarity(a: String, b: String): Double {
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
        return (max - dp[s2.length][s1.length]).toDouble() / max
    }

    private fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "").replace(Regex("[^\\w\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull
}
