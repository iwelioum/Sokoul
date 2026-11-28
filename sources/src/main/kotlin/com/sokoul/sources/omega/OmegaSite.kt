package com.sokoul.sources.omega

import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.hostOf
import org.jsoup.Jsoup
import java.net.URI

/** FrenchCloud's film and series pages read without the network: the players each one lists. */
internal object OmegaSite {
    /** A film page's players (source list and mirrors), each once; `fullhd` is FrenchCloud's 1080p mark. */
    fun movieLinks(source: String, html: String, cloudBase: String): List<SourceLink> {
        val doc = Jsoup.parse(html, cloudBase)
        if (doc.select("._player").isEmpty()) return emptyList()
        val seen = HashSet<String>()
        return doc.select("._source_list li[data-link], ._player-mirrors li[data-link]").mapNotNull { el ->
            val link = normalizeLink(el.attr("data-link"), cloudBase) ?: return@mapNotNull null
            if (!seen.add(link)) return@mapNotNull null
            val quality = if (el.hasClass("fullhd")) "1080p" else null
            SourceLink(source, hostOf(link) ?: source, link, null, quality, LinkFormat.Embed)
        }
    }

    /** A series page's players for [season] × [episode], by the season tab's number and the episode's label. */
    fun episodeLinks(source: String, html: String, cloudBase: String, season: Int, episode: Int): List<SourceLink> {
        val doc = Jsoup.parse(html, cloudBase)
        if (doc.select("._root").isEmpty()) return emptyList()
        val seasonNumbers = HashMap<String, Int>()
        for (tab in doc.select("._stab[data-season]")) {
            val num = Regex("\\d+").find(tab.text())?.value?.toIntOrNull() ?: continue
            seasonNumbers[tab.attr("data-season")] = num
        }
        val group = doc.select("._grp[data-season]").firstOrNull { seasonNumbers[it.attr("data-season")] == season }
            ?: return emptyList()
        val seen = HashSet<String>()
        return group.select("._ep[data-link]").mapNotNull { ep ->
            val link = normalizeLink(ep.attr("data-link"), cloudBase) ?: return@mapNotNull null
            val label = ep.attr("data-label").orEmpty()
            // "S02E03" has no word boundary before its E: the season prefix is part of the match.
            val epNum = Regex("(?:\\bS\\d+|\\b)E(\\d+)\\b", RegexOption.IGNORE_CASE).find(label)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("\\d+").find(ep.selectFirst("._epn")?.text().orEmpty())?.value?.toIntOrNull()
                ?: return@mapNotNull null
            if (epNum != episode || !seen.add(link)) return@mapNotNull null
            val title = ep.selectFirst("._ept")?.text()?.trim().orEmpty().ifEmpty { label }
            val lang = if (Regex("vostfr", RegexOption.IGNORE_CASE).containsMatchIn("$label $title")) "VOSTFR" else "VF"
            SourceLink(source, hostOf(link) ?: source, link, audioLanguageOf(lang), null, LinkFormat.Embed)
        }
    }

    /** An absolute http(s) player address off FrenchCloud itself (its own pages are not players). */
    fun normalizeLink(value: String?, cloudBase: String): String? {
        val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val absolute = when {
            v.startsWith("//") -> "https:$v"
            v.startsWith("http", ignoreCase = true) -> v
            else -> "${cloudBase.trimEnd('/')}/${v.trimStart('/')}"
        }
        val uri = runCatching { URI(absolute) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
        val host = uri.host?.lowercase() ?: return null
        val own = runCatching { URI(cloudBase).host?.lowercase() }.getOrNull()
        if (host == own || host == "frenchcloud.cam" || host.endsWith(".frenchcloud.cam")) return null
        return uri.toString()
    }
}
