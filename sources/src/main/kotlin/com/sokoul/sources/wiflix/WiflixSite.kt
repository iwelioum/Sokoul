package com.sokoul.sources.wiflix

import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.hostOf
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.text.Normalizer

/** Wiflix/Flemmix pages read without the network: the DLE search result to open, then its players. */
internal object WiflixSite {
    private val CHALLENGE = Regex("cf-chl-|just a moment|Un instant, s'il vous plait", RegexOption.IGNORE_CASE)
    private val SKIP_HOSTS = Regex("up4fun\\.top|up4stream", RegexOption.IGNORE_CASE)
    private val EPISODE_CLASS = Regex("ep(\\d+)(vf|vs)")

    /** A Cloudflare or DDoS-guard wall in place of the page. */
    fun challenged(html: String) = CHALLENGE.containsMatchIn(html)

    /** The search result closest to [query] (half alike at least) and of the right kind, as an absolute address. */
    fun pick(html: String, site: String, query: String, isSeries: Boolean): String? {
        val doc = Jsoup.parse(html, site)
        val seasonRe = Regex("\\s+saison\\s+(\\d+).*$", RegexOption.IGNORE_CASE)
        val wantedSeason = seasonRe.find(query)?.groupValues?.get(1)?.toIntOrNull()
        // Titles are compared without their "Saison N"; the season number must then be the one asked.
        val target = normalize(query.replace(seasonRe, ""))
        var best: String? = null
        var bestSim = 0.0
        for (block in doc.select("div.mov").not("#no-results-rec .mov")) {
            val link = block.selectFirst("a.mov-t") ?: continue
            val href = link.absUrl("href").ifEmpty { continue }
            val resultTitle = link.text().trim()
            if (resultTitle.length < 2) continue
            val resultIsSeries = "/serie-" in href || "saison" in resultTitle.lowercase()
            if (isSeries != resultIsSeries) continue
            val resultSeason = seasonRe.find(resultTitle)?.groupValues?.get(1)?.toIntOrNull()
            if (wantedSeason != null && resultSeason != null && resultSeason != wantedSeason) continue
            val sim = similarity(normalize(resultTitle.replace(seasonRe, "")), target)
            if (sim > bestSim && sim >= 0.5) { bestSim = sim; best = href }
        }
        return best
    }

    /**
     * The page's players: the `epNvf`/`epNvs` divs of a series (only [episode]'s), or the film's tabs. Each link
     * decoded from `data-v` (base64 + ROT13) or `loadVideo('…')`, named by its host, VF or VOSTFR by its block.
     */
    fun players(source: String, html: String, pageUrl: String, episode: Int?): List<SourceLink> {
        val doc = Jsoup.parse(html, pageUrl)
        val links = mutableListOf<SourceLink>()
        val episodeDivs = doc.select("div[class*=ep][class*=vf], div[class*=ep][class*=vs]")
        if (episodeDivs.isNotEmpty()) {
            for (div in episodeDivs) {
                val match = EPISODE_CLASS.find(div.attr("class")) ?: continue
                val epNum = match.groupValues[1].toIntOrNull() ?: continue
                if (episode != null && epNum != episode) continue
                val type = if (match.groupValues[2] == "vf") "VF" else "VOSTFR"
                for (a in div.select("a[data-v], a[onclick]")) link(source, a, type)?.let(links::add)
            }
        } else if (episode == null) {
            for (a in doc.select(".tabs-sel a[data-v], .tabs-sel a[onclick]")) {
                val label = a.selectFirst("span")?.text()?.trim().orEmpty()
                link(source, a, if ("vostfr" in label.lowercase()) "VOSTFR" else "VF")?.let(links::add)
            }
        }
        return links.distinctBy { it.url }
    }

    private fun link(source: String, a: Element, type: String): SourceLink? {
        val url = linkUrl(a) ?: return null
        if (SKIP_HOSTS.containsMatchIn(url)) return null
        val processed = processUrl(url, a.selectFirst("span")?.text()?.trim().orEmpty())
        if (!processed.startsWith("http")) return null
        return SourceLink(source, hostOf(processed) ?: source, processed, audioLanguageOf(type), null, LinkFormat.Embed)
    }

    private fun linkUrl(a: Element): String? {
        decodeStream(a.attr("data-v"))?.let { return it }
        return Regex("loadVideo\\('([^']+)'\\)").find(a.attr("onclick"))?.groupValues?.get(1)
            ?.let { if (it.startsWith("//")) "https:$it" else it }
    }

    /** `data-v`: an address as is, or base64 of its ROT13. */
    fun decodeStream(value: String): String? {
        if (value.isBlank()) return null
        if (Regex("^(https?:)?//", RegexOption.IGNORE_CASE).containsMatchIn(value)) return if (value.startsWith("//")) "https:$value" else value
        return try {
            String(java.util.Base64.getDecoder().decode(value.trim())).replace(Regex("[a-zA-Z]")) { m ->
                val c = m.value[0]
                val base = if (c <= 'Z') 65 else 97
                ((c.code - base + 13) % 26 + base).toChar().toString()
            }.takeIf { it.startsWith("http") }
        } catch (_: Exception) { null }
    }

    /** Wiflix's own aliases put back on the hosts the resolvers know (tipfly → oneupload, voe mirrors → voe.sx). */
    fun processUrl(url: String, label: String): String {
        if ("tipfly.xyz" in url) {
            Regex("tipfly\\.xyz/em-?\\d+-(.+)").find(url)?.let { return "https://oneupload.net/embed-${it.groupValues[1]}.html" }
        }
        if (label.equals("voe", ignoreCase = true) || "jilliandescribecompany.com" in url) {
            return url.replace(Regex("^https?://[^/]+"), "https://voe.sx")
        }
        return url
    }

    fun normalize(str: String): String = Normalizer.normalize(str.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "")
        .replace(Regex("[^\\w\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    fun similarity(s1: String, s2: String): Double {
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
        return (max - dp[s2.length][s1.length]).toDouble() / max
    }
}
