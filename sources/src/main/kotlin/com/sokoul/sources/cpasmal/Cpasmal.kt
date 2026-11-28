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
        val links = CpasmalSite.movieCalls(html).take(MAX_PLAYERS).mapNotNull { call ->
            val ajax = get("$baseUrl/engine/ajax/getxfield.php?id=${enc(call.id)}&xfield=${enc(call.xfield)}&token=${enc(call.token)}") ?: return@mapNotNull null
            val src = CpasmalSite.iframeSrc(ajax) ?: return@mapNotNull null
            link(src, call.vostfr)
        }
        return CpasmalSite.sortByPriority(links)
    }

    private suspend fun seriesLinks(title: String, year: String?, season: Int, episode: Int): List<SourceLink>? {
        val showUrl = search(title, year, "tv") ?: return null
        val seasonUrl = CpasmalSite.seasonUrl(get(showUrl) ?: return null, showUrl, season) ?: return null
        val episodeUrl = CpasmalSite.episodeUrl(seasonUrl, episode)
        val epHtml = get(episodeUrl) ?: return null
        val links = CpasmalSite.episodeCalls(epHtml).take(MAX_PLAYERS).mapNotNull { call ->
            val src = if (call.redirect) {
                getRedirectLocation("$baseUrl/episode/${enc(call.id)}/${enc(call.xfield)}")?.takeIf { it.startsWith("http") }
            } else {
                val form = FormBody.Builder().add("id", call.id).add("xfield", call.xfield).add("action", "playEpisode").build()
                post("$baseUrl/engine/inc/serial/app/ajax/Season.php", form, episodeUrl)?.let(CpasmalSite::iframeSrc)
            } ?: return@mapNotNull null
            link(src, call.vostfr)
        }
        return CpasmalSite.sortByPriority(links)
    }

    private fun link(url: String, vostfr: Boolean) =
        SourceLink(name, hostOf(url) ?: name, url, audioLanguageOf(if (vostfr) "VOSTFR" else "VF"), null, LinkFormat.Embed)

    private fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")

    private fun searchForm(story: String) = FormBody.Builder()
        .add("do", "search").add("subaction", "search")
        .add("search_start", "1").add("full_search", "0").add("story", story).build()

    private suspend fun search(title: String, year: String?, type: String): String? {
        val html = post("$baseUrl/index.php", searchForm(title), "$baseUrl/") ?: return null
        val best = CpasmalSite.best(html, baseUrl, title, year, type)
        if (best != null && best.score >= 20) return best.url
        // A second search with the year, for the titles too common to come up first.
        if (year != null) {
            val html2 = post("$baseUrl/index.php", searchForm("$title $year"), "$baseUrl/") ?: return best?.url
            CpasmalSite.closeMatch(html2, baseUrl, title, type)?.let { return it }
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

    private companion object {
        /** Each player costs one AJAX call: a page listing dozens is cut here. */
        const val MAX_PLAYERS = 12
    }
}
