package com.sokoul.sources.wiflix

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
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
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
        val titles = listOfNotNull(fr?.title, fr?.originalTitle).map(String::trim).filter(String::isNotEmpty).distinct()
        for (title in titles.take(MAX_QUERIES)) {
            val pageUrl = page(title, movie, season) ?: continue
            val html = get(pageUrl) ?: continue
            WiflixSite.players(name, html, pageUrl, episode).takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    private suspend fun page(title: String, movie: Boolean, season: Int?): String? {
        val key = "$title:$movie:${season ?: 0}"
        pages[key]?.takeIf { it.first > now() }?.let { return it.second.ifEmpty { null } }
        val query = if (!movie && season != null) "$title Saison $season" else title
        val html = post(query) ?: return null
        // A wall in place of the results is "could not ask", not "not on the site": never remembered.
        if (WiflixSite.challenged(html)) { siteTrace()?.note(com.sokoul.sources.SourceResult.BLOCKED); return null }
        val url = WiflixSite.pick(html, site, query, !movie)
        pages[key] = if (url == null) (now() + HOUR_MS) to "" else (now() + DAY_MS) to url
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
        const val MAX_QUERIES = 3
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
