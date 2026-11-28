package com.sokoul.sources.kisskh

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.CatalogueDns
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.siteTrace
import com.sokoul.sources.traced
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * KissKH read by the app: search drama by title, match by TMDB, resolve episode with kkey, stream URL.
 * The kkey is AES-128-CBC encrypted with the approved algorithm constants from the KissKH bundle ([KissKHSite]).
 * Its CDN answers only with the site as Referer/Origin, so each link carries them.
 */
class KissKH(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    private val providerBase: String = "https://kisskh.do",
    dns: okhttp3.Dns = CatalogueDns(http),
) : WebSource {
    override val name = "KissKH"
    private val client = http.newBuilder().dns(dns).callTimeout(15, TimeUnit.SECONDS).followRedirects(true).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cache = ConcurrentHashMap<String, Pair<Long, Int>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        if (!query.movie && query.episode == null) return null
        val dramaId = drama(query) ?: return null
        val drama = getDrama(dramaId) ?: return null
        val episodeId = KissKHSite.episodeId(drama, if (query.movie) null else query.episode) ?: return null
        val kkey = KissKHSite.computeKkey("episode", episodeId) ?: return null
        val mediaUrl = getEpisodeMedia(episodeId, kkey) ?: return null
        return listOf(KissKHSite.link(name, mediaUrl, providerBase))
    }

    private suspend fun drama(query: SourceQuery): Int? {
        val key = "${query.kind}:${query.tmdbId}"
        cache[key]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second.takeIf { v -> v > 0 } }

        val en = tmdb(if (query.movie) "movie" else "tv", query.tmdbId, "en-US")
        val fr = tmdb(if (query.movie) "movie" else "tv", query.tmdbId, "fr-FR")
        val titles = listOfNotNull(fr?.title, en?.title, en?.originalTitle).distinct()
        if (titles.isEmpty()) return null

        var bestId: Int? = null
        for (title in titles.take(KissKHSite.MAX_QUERIES)) {
            val results = search(title) ?: continue
            val matched = KissKHSite.matchBest(results, titles, query.kind)
            if (matched != null) { bestId = matched; break }
        }

        if (bestId != null || siteTrace()?.failure == null) {
            cache[key] = (System.currentTimeMillis() + if (bestId != null) DAY_MS else HOUR_MS) to (bestId ?: -1)
        }
        return bestId
    }

    private suspend fun search(query: String): JsonArray? {
        val url = "$providerBase/api/DramaList/Search?q=${URLEncoder.encode(query.take(200), "UTF-8")}&type=0"
        val body = get(url) ?: return null
        return runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull()
    }

    private suspend fun getDrama(dramaId: Int): JsonObject? {
        val url = "$providerBase/api/DramaList/Drama/$dramaId?isq=false"
        val body = get(url) ?: return null
        return runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
    }

    private suspend fun getEpisodeMedia(episodeId: Int, kkey: String): String? {
        val url = "$providerBase/api/DramaList/Episode/$episodeId.png?err=false&ts=null&time=null&kkey=${URLEncoder.encode(kkey, "UTF-8")}"
        val body = get(url) ?: return null
        return KissKHSite.mediaUrl(body)
    }

    private suspend fun get(url: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(
                    Request.Builder().url(u)
                        .header("Referer", "$providerBase/")
                        .header("Accept", "application/json")
                        .header("User-Agent", USER_AGENT)
                        .build()
                ).execute().use { r ->
                    trace?.answer(u, r)
                    if (r.isSuccessful) r.body?.string() else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private companion object {
        const val HOUR_MS = 60 * 60_000L
        const val DAY_MS = 24 * HOUR_MS
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
