package com.sokoul.sources.omega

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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Omega (FrenchCloud): TMDB → IMDb ID → scrape frenchcloud.cam for player embeds.
 * Movies use `/film/{imdbNum}`, series use `/serial/{imdbNum}` with season/episode tabs.
 */
class Omega(
    http: OkHttpClient,
    private val imdbId: suspend (kind: String, tmdbId: Int) -> String?,
    private val cloudBase: String = "https://frenchcloud.cam",
    dns: okhttp3.Dns = CatalogueDns(http),
) : WebSource {
    override val name = "Omega"
    private val client = http.newBuilder().dns(dns).callTimeout(15, TimeUnit.SECONDS).followRedirects(true).build()
    private val pages = ConcurrentHashMap<String, Pair<Long, List<SourceLink>>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        val key = "${query.kind}:${query.tmdbId}:${query.season ?: 0}:${query.episode ?: 0}"
        pages[key]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second.ifEmpty { null } }

        val imdb = imdbId(query.kind, query.tmdbId) ?: return null
        val imdbNum = imdb.removePrefix("tt")
        if (!imdbNum.all { it.isDigit() }) return null

        val result = if (query.movie) movieLinks(imdbNum) else tvLinks(imdbNum, query)
        pages[key] = (System.currentTimeMillis() + CACHE_MS) to result.orEmpty()
        return result
    }

    private suspend fun movieLinks(imdbNum: String): List<SourceLink>? {
        val html = get("$cloudBase/film/$imdbNum") ?: return null
        val doc = Jsoup.parse(html, cloudBase)
        if (doc.select("._player").isEmpty()) return null

        val seen = HashSet<String>()
        return doc.select("._source_list li[data-link], ._player-mirrors li[data-link]").mapNotNull { el ->
            val link = normalizeLink(el.attr("data-link")) ?: return@mapNotNull null
            if (!seen.add(link)) return@mapNotNull null
            SourceLink(name, hostOf(link) ?: name, link, null, if (el.hasClass("fullhd")) "HD" else null, LinkFormat.Embed)
        }.ifEmpty { null }
    }

    private suspend fun tvLinks(imdbNum: String, query: SourceQuery): List<SourceLink>? {
        val season = query.season ?: return null
        val episode = query.episode ?: return null
        val html = get("$cloudBase/serial/$imdbNum") ?: return null
        val doc = Jsoup.parse(html, cloudBase)
        if (doc.select("._root").isEmpty()) return null

        val seasonNumbers = HashMap<String, Int>()
        for (tab in doc.select("._stab[data-season]")) {
            val num = Regex("\\d+").find(tab.text())?.value?.toIntOrNull() ?: continue
            seasonNumbers[tab.attr("data-season")] = num
        }

        val group = doc.select("._grp[data-season]").firstOrNull { seasonNumbers[it.attr("data-season")] == season }
            ?: return null

        return group.select("._ep[data-link]").mapNotNull { ep ->
            val link = normalizeLink(ep.attr("data-link")) ?: return@mapNotNull null
            val label = ep.attr("data-label").orEmpty()
            val numMatch = Regex("\\bE(\\d+)\\b", RegexOption.IGNORE_CASE).find(label)
                ?: Regex("\\d+").find(ep.selectFirst("._epn")?.text().orEmpty())
            val epNum = numMatch?.value?.toIntOrNull() ?: return@mapNotNull null
            if (epNum != episode) return@mapNotNull null

            val title = ep.selectFirst("._ept")?.text()?.trim().orEmpty().ifEmpty { label }
            val lang = if (Regex("vostfr", RegexOption.IGNORE_CASE).containsMatchIn("$label $title")) "VOSTFR" else "VF"
            SourceLink(name, hostOf(link) ?: name, link, audioLanguageOf(lang), null, LinkFormat.Embed)
        }.ifEmpty { null }
    }

    private fun normalizeLink(value: String?): String? {
        val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = runCatching { URI(if (v.startsWith("http")) v else "$cloudBase$v") }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
        val host = uri.host?.lowercase() ?: return null
        if (host == "frenchcloud.cam" || host.endsWith(".frenchcloud.cam")) return null
        return uri.toString()
    }

    private suspend fun get(url: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(
                    Request.Builder().url(u)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", "$cloudBase/")
                        .build()
                ).execute().use { r ->
                    trace?.answer(u, r)
                    if (r.isSuccessful) r.body?.string() else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private companion object {
        const val CACHE_MS = 6 * 60 * 60_000L
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
