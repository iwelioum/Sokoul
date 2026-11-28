package com.sokoul.sources.cpasmal

import com.sokoul.sources.SourceLink
import com.sokoul.sources.hostOf
import org.jsoup.Jsoup
import java.text.Normalizer

/** Cpasmal (DLE) pages read without the network: search scoring, the players' AJAX calls, the iframe they answer. */
internal object CpasmalSite {
    data class Scored(val url: String, val score: Int)

    /** A film page's `getxfield('id','xfield','token')` call, VOSTFR when the field says so. */
    data class MovieCall(val id: String, val xfield: String, val token: String) { val vostfr get() = xfield.contains("vostfr", true) }

    /** An episode page's player: a redirect (`/episode/id/xfield`) or a `playEpisode` POST. */
    data class EpisodeCall(val id: String, val xfield: String, val redirect: Boolean) { val vostfr get() = xfield.contains("vostfr", true) }

    private val PRIORITY = listOf("voe", "uqload")

    /** The best result of [type] for [title] (and [year]): exact title 100, start/end up to 50, ±year bonus. */
    fun best(html: String, baseUrl: String, title: String, year: String?, type: String): Scored? {
        val norm = normalize(title)
        if (norm.isEmpty()) return null
        val results = mutableListOf<Scored>()
        for (el in Jsoup.parse(html, baseUrl).select("div.thumb")) {
            if (!kindMatches(el, type)) continue
            val link = el.selectFirst("a.th-img")?.absUrl("href")?.ifEmpty { null } ?: continue
            val tText = normalize(el.selectFirst(".th-desc .th-capt")?.text()?.replace(Regex("\\s*\\(\\d{4}\\)\\s*"), " ")?.trim() ?: continue)
            if (tText.isEmpty()) continue
            var score = when {
                tText == norm -> 100
                tText.startsWith("$norm ") || tText.endsWith(" $norm") -> (50 * (norm.length.toDouble() / tText.length)).toInt().coerceIn(5, 50)
                tText.contains(norm) -> 5
                norm.contains(tText) -> 3
                else -> continue
            }
            val yText = el.selectFirst(".th-desc .th-year")?.text()?.replace(Regex("\\D"), "")?.toIntOrNull()
            val wanted = year?.toIntOrNull()
            if (wanted != null && yText != null) {
                val diff = kotlin.math.abs(yText - wanted)
                score += when { diff == 0 -> 50; diff == 1 -> 20; diff > 5 -> -100; else -> -30 }
            }
            if (score > 0) results += Scored(link, score)
        }
        return results.maxByOrNull { it.score }
    }

    /** A result of [type] whose title is [title] or starts/ends with it (the "title year" retry). */
    fun closeMatch(html: String, baseUrl: String, title: String, type: String): String? {
        val norm = normalize(title)
        if (norm.isEmpty()) return null
        return Jsoup.parse(html, baseUrl).select("div.thumb").firstNotNullOfOrNull { el ->
            if (!kindMatches(el, type)) return@firstNotNullOfOrNull null
            val tText = normalize(el.selectFirst(".th-desc .th-capt")?.text()?.replace(Regex("\\s*\\(\\d{4}\\)\\s*"), " ")?.trim() ?: return@firstNotNullOfOrNull null)
            if (tText == norm || tText.startsWith("$norm ") || tText.endsWith(" $norm")) el.selectFirst("a.th-img")?.absUrl("href")?.ifEmpty { null } else null
        }
    }

    private fun kindMatches(el: org.jsoup.nodes.Element, type: String) = when (type) {
        "movie" -> el.selectFirst(".th-Film") != null
        "tv" -> el.selectFirst(".th-Serie") != null
        else -> true
    }

    fun movieCalls(html: String): List<MovieCall> = Jsoup.parse(html).select(".liens-c .lien").mapNotNull { el ->
        Regex("getxfield\\('([^']*)',\\s*'([^']*)',\\s*'([^']*)'\\)").find(el.attr("onclick"))?.destructured
            ?.let { (id, xfield, token) -> MovieCall(id, xfield, token) }
    }

    /** The show page's link to "Saison [season]". */
    fun seasonUrl(html: String, showUrl: String, season: Int): String? =
        Jsoup.parse(html, showUrl).select(".th-seas").firstOrNull { el ->
            Regex("^saison\\s+(\\d+)$", RegexOption.IGNORE_CASE).find(el.selectFirst(".th-count")?.text()?.trim().orEmpty())
                ?.groupValues?.get(1)?.toIntOrNull() == season
        }?.let { it.closest("a") ?: it.selectFirst("a") }?.absUrl("href")?.ifEmpty { null }

    /** `…/saison-2.html` → `…/saison-2/5-episode.html`. */
    fun episodeUrl(seasonUrl: String, episode: Int) = "${seasonUrl.removeSuffix(".html")}/$episode-episode.html"

    fun episodeCalls(html: String): List<EpisodeCall> = Jsoup.parse(html).select(".liens-c .lien").mapNotNull { el ->
        val onclick = el.attr("onclick")
        Regex("getxfield\\s*\\(\\s*this\\s*,\\s*'(\\d+)'\\s*,\\s*'(\\w+)'\\s*,\\s*'serial'").find(onclick)?.destructured?.let { (id, xfield) ->
            return@mapNotNull if (Regex("_(vf|vostfr)$", RegexOption.IGNORE_CASE).containsMatchIn(xfield)) EpisodeCall(id, xfield, true) else null
        }
        Regex("playEpisode\\(this,\\s*'([^']*)',\\s*'([^']*)'\\)").find(onclick)?.destructured?.let { (id, xfield) -> EpisodeCall(id, xfield, false) }
    }

    /** The player address an AJAX answer frames, absolute http(s) only. */
    fun iframeSrc(html: String): String? {
        val src = Jsoup.parse(html).selectFirst("iframe[src]")?.attr("src")
            ?: Regex("src=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            ?: return null
        val url = src.trim().let { if (it.startsWith("//")) "https:$it" else it }
        return url.takeIf { it.startsWith("http") && hostOf(it) != null }
    }

    /** Voe then Uqload first, the hosts that start the fastest from Cpasmal. */
    fun sortByPriority(links: List<SourceLink>): List<SourceLink> = links.distinctBy { it.url }.sortedBy { link ->
        val host = hostOf(link.url).orEmpty()
        PRIORITY.indexOfFirst { host.contains(it, true) }.let { if (it >= 0) it else PRIORITY.size }
    }

    fun normalize(str: String): String = Normalizer.normalize(str.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "")
        .replace(Regex("[:\\s\\-.,!?'\"()]+"), " ").replace(Regex("\\s+"), " ").trim()
}
