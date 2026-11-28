package com.sokoul.sources.omega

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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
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
        val imdbNum = imdb.trim().removePrefix("tt")
        if (imdbNum.isEmpty() || !imdbNum.all { it.isDigit() }) return null

        val result = if (query.movie) movieLinks(imdbNum) else tvLinks(imdbNum, query)
        // A page that could not be read is asked again next time, not remembered as "nothing" for hours.
        if (result != null || siteTrace()?.failure == null) pages[key] = (System.currentTimeMillis() + CACHE_MS) to result.orEmpty()
        return result
    }

    private suspend fun movieLinks(imdbNum: String): List<SourceLink>? {
        val html = get("$cloudBase/film/$imdbNum") ?: return null
        return OmegaSite.movieLinks(name, html, cloudBase).ifEmpty { null }
    }

    private suspend fun tvLinks(imdbNum: String, query: SourceQuery): List<SourceLink>? {
        val season = query.season ?: return null
        val episode = query.episode ?: return null
        val html = get("$cloudBase/serial/$imdbNum") ?: return null
        return OmegaSite.episodeLinks(name, html, cloudBase, season, episode).ifEmpty { null }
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
