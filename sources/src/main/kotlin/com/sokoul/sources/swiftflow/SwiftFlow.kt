package com.sokoul.sources.swiftflow

import com.sokoul.sources.CatalogueDns
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.siteTrace
import com.sokoul.sources.traced
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
 * SwiftFlow: a JSON API keyed by TMDB id. Movies and series each have a player iframe endpoint.
 * No scraping — the API returns source metadata and the player URL is built from the route.
 */
class SwiftFlow(
    http: OkHttpClient,
    private val apiBase: () -> String,
    private val apiKey: () -> String,
    dns: okhttp3.Dns = CatalogueDns(http),
) : WebSource {
    override val name = "SwiftFlow"
    private val client = http.newBuilder().dns(dns).callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cache = ConcurrentHashMap<String, Pair<Long, List<SourceLink>?>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        val base = apiBase().trimEnd('/')
        val key = apiKey()
        if (base.isBlank() || key.isBlank()) return null

        val cacheKey = "${query.kind}:${query.tmdbId}:${query.season ?: 0}:${query.episode ?: 0}"
        cache[cacheKey]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second }

        val result = if (query.movie) movieLinks(base, key, query) else seriesLinks(base, key, query)
        cache[cacheKey] = (System.currentTimeMillis() + CACHE_MS) to result
        return result
    }

    private suspend fun movieLinks(base: String, key: String, query: SourceQuery): List<SourceLink>? {
        val data = fetch("$base/api/v1/index.php?route=movies/${query.tmdbId}&api_key=$key") ?: return null
        val sources = data["sources"] as? JsonArray ?: return null
        if (sources.isEmpty()) return null

        val playerUrl = "$base/api/v1/index.php?route=movies/${query.tmdbId}/player&api_key=$key"
        val lang = dominantLanguage(sources)
        val quality = qualityLabel(sources.firstOrNull() as? JsonObject)

        return listOf(SourceLink(name, name, playerUrl, lang, quality.ifEmpty { null }, LinkFormat.Embed))
    }

    private suspend fun seriesLinks(base: String, key: String, query: SourceQuery): List<SourceLink>? {
        val season = query.season ?: return null
        val episode = query.episode ?: return null

        val data = fetch("$base/api/v1/index.php?route=series/${query.tmdbId}&api_key=$key") ?: return null
        val seasons = data["seasons"] as? JsonArray ?: return null

        val seasonObj = seasons.firstOrNull { s ->
            (s as? JsonObject)?.get("season")?.let { it as? JsonPrimitive }?.contentOrNull
                ?.replace(Regex("\\D"), "")?.toIntOrNull() == season
        } as? JsonObject ?: return null

        val episodes = seasonObj["episodes"] as? JsonArray ?: return null
        val ep = episodes.firstOrNull { e ->
            (e as? JsonObject)?.get("episode_number")?.let { it as? JsonPrimitive }?.contentOrNull?.toIntOrNull() == episode
        } as? JsonObject ?: return null

        val lang = ep["language"]?.let { it as? JsonPrimitive }?.contentOrNull?.let(::audioLanguageOf)
        val quality = qualityLabel(ep)
        val playerUrl = "$base/api/v1/index.php?route=series/${query.tmdbId}/player&api_key=$key&season=$season&episode=$episode"

        return listOf(SourceLink(name, name, playerUrl, lang, quality.ifEmpty { null }, LinkFormat.Embed))
    }

    private suspend fun fetch(url: String): JsonObject? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(Request.Builder().url(u).header("Accept", "application/json").build()).execute().use { r ->
                    trace?.answer(u, r)
                    if (!r.isSuccessful) return@withContext null
                    val body = r.body?.string() ?: return@withContext null
                    val parsed = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return@withContext null
                    if ((parsed["success"] as? JsonPrimitive)?.booleanOrNull != true) return@withContext null
                    parsed["data"] as? JsonObject
                }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private fun dominantLanguage(sources: JsonArray) =
        if (sources.all { (it as? JsonObject)?.get("language")?.let { l -> l as? JsonPrimitive }?.contentOrNull?.contains("vostfr", true) == true })
            audioLanguageOf("VOSTFR") else audioLanguageOf("VF")

    private fun qualityLabel(obj: JsonObject?): String {
        if (obj == null) return ""
        val q = obj["quality"]?.let { it as? JsonPrimitive }?.contentOrNull?.takeIf { it != "Unknown" }
        val s = obj["size"]?.let { it as? JsonPrimitive }?.contentOrNull?.takeIf { it.isNotBlank() }
        return listOfNotNull(q, s).joinToString(" · ")
    }

    private companion object {
        const val CACHE_MS = 60 * 60_000L
    }
}
