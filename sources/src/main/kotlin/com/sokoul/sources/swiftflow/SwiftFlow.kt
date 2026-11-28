package com.sokoul.sources.swiftflow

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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * SwiftFlow: a partner JSON API keyed by TMDB id. Its answer lists the media files beside each title; when it gives
 * none, the player page is read for what it plays. The API and player addresses carry the key and never leave here:
 * not as a link, not in a name, not in a log.
 */
class SwiftFlow(
    http: OkHttpClient,
    private val apiBase: () -> String,
    private val apiKey: () -> String,
    dns: okhttp3.Dns = CatalogueDns(http),
) : WebSource {
    override val name = "SwiftFlow"
    private val client = http.newBuilder().dns(dns).callTimeout(15, TimeUnit.SECONDS).followRedirects(true).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cache = ConcurrentHashMap<String, Pair<Long, List<SourceLink>>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        val base = apiBase().trim().trimEnd('/')
        val key = apiKey().trim()
        if (base.isBlank() || key.isBlank()) return null
        if (!query.movie && (query.season == null || query.episode == null)) return null

        val cacheKey = "${query.kind}:${query.tmdbId}:${query.season ?: 0}:${query.episode ?: 0}"
        cache[cacheKey]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second.ifEmpty { null } }

        val result = if (query.movie) movieLinks(base, key, query.tmdbId) else seriesLinks(base, key, query.tmdbId, query.season!!, query.episode!!)
        if (result != null || siteTrace()?.failure == null) cache[cacheKey] = (System.currentTimeMillis() + CACHE_MS) to result.orEmpty()
        return result
    }

    private suspend fun movieLinks(base: String, key: String, tmdbId: Int): List<SourceLink>? {
        val data = fetch(api(base, "movies/$tmdbId", key)) ?: return null
        val entries = SwiftFlowSite.movieEntries(data)
        if (entries.isEmpty()) return null
        SwiftFlowSite.links(name, entries, key).takeIf { it.isNotEmpty() }?.let { return it }
        val vostfrOnly = entries.all { SwiftFlowSite.language(it) == com.sokoul.iptv.domain.AudioLanguage.VOSTFR }
        return player(api(base, "movies/$tmdbId/player", key), key, if (vostfrOnly) "VOSTFR" else "VF", SwiftFlowSite.quality(entries.first()))
    }

    private suspend fun seriesLinks(base: String, key: String, tmdbId: Int, season: Int, episode: Int): List<SourceLink>? {
        val data = fetch(api(base, "series/$tmdbId", key)) ?: return null
        val entries = SwiftFlowSite.episodeEntries(data, season, episode)
        if (entries.isEmpty()) return null
        SwiftFlowSite.links(name, entries, key).takeIf { it.isNotEmpty() }?.let { return it }
        val first = entries.first()
        val lang = (first["language"] as? JsonPrimitive)?.contentOrNull
        return player(api(base, "series/$tmdbId/player", key) + "&season=$season&episode=$episode", key, lang, SwiftFlowSite.quality(first))
    }

    private fun api(base: String, route: String, key: String) =
        "$base/api/v1/index.php?route=$route&api_key=${java.net.URLEncoder.encode(key, "UTF-8")}"

    private suspend fun player(url: String, key: String, language: String?, quality: String?): List<SourceLink>? {
        val html = get(url, "text/html") ?: return null
        return SwiftFlowSite.fromPlayerPage(name, html, url, key, language, quality).ifEmpty { null }
    }

    private suspend fun fetch(url: String): JsonObject? {
        val body = get(url, "application/json") ?: return null
        val parsed = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        if ((parsed["success"] as? JsonPrimitive)?.booleanOrNull != true) return null
        return parsed["data"] as? JsonObject
    }

    private suspend fun get(url: String, accept: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(Request.Builder().url(u).header("Accept", accept).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                    trace?.answer(u, r)
                    if (r.isSuccessful) r.body?.string() else null
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private companion object {
        const val CACHE_MS = 60 * 60_000L
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
