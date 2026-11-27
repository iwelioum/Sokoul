package com.sokoul.sources.cpasmal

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
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Cpasmal read the way the Sokoul server reads it: DLE search → page → getxfield/playEpisode AJAX → iframe URLs,
 * split by VF/VOSTFR from the xfield name.
 */
class Cpasmal(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    private val baseUrl: String = "https://cpasmal.top",
    dns: okhttp3.Dns = CatalogueDns(http),
) : WebSource {
    override val name = "Cpasmal"
    private val client = http.newBuilder().dns(dns).callTimeout(20, TimeUnit.SECONDS).followRedirects(true).build()
    private val noFollowClient = http.newBuilder().dns(dns).callTimeout(20, TimeUnit.SECONDS).followRedirects(false).build()
    private val pages = ConcurrentHashMap<String, Pair<Long, String>>()
    private val PRIORITY = listOf("voe", "uqload")

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        val fr = tmdb(query.kind, query.tmdbId, "fr-FR")
        val title = fr?.title ?: fr?.originalTitle ?: return null
        val year = fr?.year?.toString() ?: fr?.firstAirDate?.take(4)
        return if (query.movie) movieLinks(title, year) else seriesLinks(title, year, query.season ?: return null, query.episode ?: return null)
    }

    private suspend fun movieLinks(title: String, year: String?): List<SourceLink>? {
        val pageUrl = search(title, year, "movie") ?: return null
        val html = get(pageUrl) ?: return null
        val doc = Jsoup.parse(html, pageUrl)
        val links = mutableListOf<SourceLink>()
        for (el in doc.select(".liens-c .lien")) {
            val onclick = el.attr("onclick")
            val m = Regex("getxfield\\('([^']*)',\\s*'([^']*)',\\s*'([^']*)'\\)").find(onclick) ?: continue
            val (id, xfield, token) = m.destructured
            val lang = if (xfield.contains("vostfr", true)) "VOSTFR" else "VF"
            val ajaxUrl = "$baseUrl/engine/ajax/getxfield.php?id=$id&xfield=$xfield&token=$token"
            val ajaxHtml = get(ajaxUrl) ?: continue
            val iframeSrc = Regex("src=\"([^\"]+)\"").find(ajaxHtml)?.groupValues?.get(1) ?: continue
            links += SourceLink(name, hostOf(iframeSrc) ?: name, iframeSrc, audioLanguageOf(lang), null, LinkFormat.Embed)
        }
        return sortByPriority(links)
    }

    private suspend fun seriesLinks(title: String, year: String?, season: Int, episode: Int): List<SourceLink>? {
        val showUrl = search(title, year, "tv") ?: return null
        val showHtml = get(showUrl) ?: return null
        val showDoc = Jsoup.parse(showHtml, showUrl)
        val seasonUrl = showDoc.select(".th-seas").firstOrNull { el ->
            Regex("^saison\\s+(\\d+)$", RegexOption.IGNORE_CASE)
                .find(el.selectFirst(".th-count")?.text()?.trim() ?: "")
                ?.groupValues?.get(1)?.toIntOrNull() == season
        }?.closest("a")?.absUrl("href") ?: return null

        val episodeUrl = "${seasonUrl.removeSuffix(".html")}/$episode-episode.html"
        val epHtml = get(episodeUrl) ?: return null
        val epDoc = Jsoup.parse(epHtml, episodeUrl)
        val links = mutableListOf<SourceLink>()

        for (el in epDoc.select(".liens-c .lien")) {
            val onclick = el.attr("onclick")

            // Redirect-style: getxfield(this, 'id', 'xfield', 'serial')
            val redirectMatch = Regex("getxfield\\s*\\(\\s*this\\s*,\\s*'(\\d+)'\\s*,\\s*'(\\w+)'\\s*,\\s*'serial'").find(onclick)
            if (redirectMatch != null) {
                val (id, xfield) = redirectMatch.destructured
                if (!Regex("_(vf|vostfr)$", RegexOption.IGNORE_CASE).containsMatchIn(xfield)) continue
                val lang = if (xfield.endsWith("_vostfr", true)) "VOSTFR" else "VF"
                val ajaxUrl = "$baseUrl/episode/$id/$xfield"
                val location = getRedirectLocation(ajaxUrl)
                if (location != null && location.startsWith("http")) {
                    links += SourceLink(name, hostOf(location) ?: name, location, audioLanguageOf(lang), null, LinkFormat.Embed)
                }
                continue
            }

            // playEpisode style
            val playMatch = Regex("playEpisode\\(this,\\s*'([^']*)',\\s*'([^']*)'\\)").find(onclick) ?: continue
            val (id, xfield) = playMatch.destructured
            val lang = if (xfield.contains("vostfr", true)) "VOSTFR" else "VF"
            val form = FormBody.Builder().add("id", id).add("xfield", xfield).add("action", "playEpisode").build()
            val ajaxHtml = post("$baseUrl/engine/inc/serial/app/ajax/Season.php", form, episodeUrl) ?: continue
            val iframeSrc = Jsoup.parse(ajaxHtml).selectFirst("iframe[src]")?.attr("src") ?: continue
            links += SourceLink(name, hostOf(iframeSrc) ?: name, iframeSrc, audioLanguageOf(lang), null, LinkFormat.Embed)
        }
        return sortByPriority(links)
    }

    private suspend fun search(title: String, year: String?, type: String): String? {
        val norm = normalize(title)
        val form = FormBody.Builder()
            .add("do", "search").add("subaction", "search")
            .add("search_start", "1").add("full_search", "0").add("story", title).build()
        val html = post("$baseUrl/index.php", form, "$baseUrl/") ?: return null
        val doc = Jsoup.parse(html, baseUrl)

        data class Scored(val url: String, val score: Int)
        val results = mutableListOf<Scored>()

        for (el in doc.select("div.thumb")) {
            val link = el.selectFirst("a.th-img")?.absUrl("href") ?: continue
            val tText = normalize(el.selectFirst(".th-desc .th-capt")?.text()?.replace(Regex("\\s*\\(\\d{4}\\)\\s*"), " ")?.trim() ?: continue)
            val yText = el.selectFirst(".th-desc .th-year")?.text()?.trim()
            val isSerie = el.selectFirst(".th-Serie") != null
            val isMovie = el.selectFirst(".th-Film") != null
            if (type == "movie" && !isMovie) continue
            if (type == "tv" && !isSerie) continue

            var score = when {
                tText == norm -> 100
                tText.startsWith("$norm ") -> (50 * (norm.length.toDouble() / tText.length)).toInt().coerceIn(5, 50)
                tText.endsWith(" $norm") -> (50 * (norm.length.toDouble() / tText.length)).toInt().coerceIn(5, 50)
                tText.contains(norm) -> 5
                norm.contains(tText) -> 3
                else -> continue
            }
            if (year != null && yText != null) {
                val diff = kotlin.math.abs((yText.replace(Regex("\\D"), "").toIntOrNull() ?: 0) - (year.toIntOrNull() ?: 0))
                score += when {
                    diff == 0 -> 50; diff == 1 -> 20; diff > 5 -> -100; else -> -30
                }
            }
            if (score > 0) results += Scored(link, score)
        }

        val best = results.maxByOrNull { it.score }
        if (best != null && best.score >= 20) return best.url

        // Retry with year appended
        if (year != null && (best == null || best.score < 140)) {
            val form2 = FormBody.Builder()
                .add("do", "search").add("subaction", "search")
                .add("search_start", "1").add("full_search", "0").add("story", "$title $year").build()
            val html2 = post("$baseUrl/index.php", form2, "$baseUrl/") ?: return best?.url
            val doc2 = Jsoup.parse(html2, baseUrl)
            for (el in doc2.select("div.thumb")) {
                val link = el.selectFirst("a.th-img")?.absUrl("href") ?: continue
                val tText = normalize(el.selectFirst(".th-desc .th-capt")?.text()?.replace(Regex("\\s*\\(\\d{4}\\)\\s*"), " ")?.trim() ?: continue)
                if (tText == norm || tText.startsWith("$norm ") || tText.endsWith(" $norm")) {
                    val isSerie = el.selectFirst(".th-Serie") != null
                    val isMovie = el.selectFirst(".th-Film") != null
                    if (type == "movie" && !isMovie) continue
                    if (type == "tv" && !isSerie) continue
                    return link
                }
            }
        }
        return best?.url
    }

    private suspend fun get(url: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(Request.Builder().url(u).header("Referer", "$baseUrl/").build()).execute().use { r ->
                    trace?.answer(u, r)
                    if (r.isSuccessful) r.body?.string() else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private suspend fun post(url: String, form: FormBody, referer: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(
                    Request.Builder().url(u).post(form)
                        .header("Origin", baseUrl).header("Referer", referer)
                        .header("Content-Type", "application/x-www-form-urlencoded").build()
                ).execute().use { r ->
                    trace?.answer(u, r)
                    if (r.isSuccessful) r.body?.string() else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private suspend fun getRedirectLocation(url: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                noFollowClient.newCall(
                    Request.Builder().url(u).header("Referer", url)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("X-Requested-With", "XMLHttpRequest").build()
                ).execute().use { r ->
                    if (r.code in 300..399) r.header("Location") else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private fun sortByPriority(links: List<SourceLink>): List<SourceLink> = links.sortedBy { link ->
        val host = hostOf(link.url) ?: ""
        val idx = PRIORITY.indexOfFirst { host.contains(it, true) }
        if (idx >= 0) idx else PRIORITY.size
    }

    private fun normalize(str: String): String = Normalizer.normalize(str.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "")
        .replace(Regex("[:\\s\\-.,!?'\"()]+"), " ").replace(Regex("\\s+"), " ").trim()
}
