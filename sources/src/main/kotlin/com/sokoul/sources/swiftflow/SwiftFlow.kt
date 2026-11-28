package com.sokoul.sources.swiftflow

import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.failureOf
import com.sokoul.sources.siteTrace
import com.sokoul.sources.traced
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * SwiftFlow's partner JSON catalogue, keyed by TMDB id. The base URL and API key are supplied by the server environment
 * (`SOKOUL_SWIFTFLOW_BASE_URL`, `SOKOUL_SWIFTFLOW_API_KEY`) and never logged; without both the source is off and answers
 * [SourceResult.NotFound] at once, without a request. Answers (a missing title too) are kept for an hour, as the legacy
 * route did: the partner allows 1000 requests a minute, and a series' one answer covers all its episodes.
 */
class SwiftFlow(
    http: OkHttpClient,
    /** Read at each search, so a base address or key changed in the settings applies without a restart. */
    private val baseUrl: () -> String?,
    private val apiKey: () -> String?,
    private val now: () -> Long = System::currentTimeMillis,
) : WebSource {
    constructor(http: OkHttpClient, baseUrl: String?, apiKey: String?, now: () -> Long = System::currentTimeMillis) :
        this(http, { baseUrl }, { apiKey }, now)

    override val name = "SwiftFlow"
    private val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    /** https only (the key travels in the query), or a local test server. */
    private val base get() = baseUrl()?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }?.toHttpUrlOrNull()
        ?.takeIf { it.scheme == "https" || (it.scheme == "http" && it.host in LOCAL_HOSTS) }
    private val key get() = apiKey()?.trim()?.takeIf(String::isNotEmpty)
    /** Route → its catalogue data, or null when SwiftFlow has no such title; with the time it expires. */
    private val answers = ConcurrentHashMap<String, Pair<Long, JsonObject?>>()

    override suspend fun find(query: SourceQuery): SourceResult {
        val baseUrl = base ?: return SourceResult.NotFound
        val secret = key ?: return SourceResult.NotFound
        return traced {
            val id = query.tmdbId.takeIf { it > 0 }?.toString() ?: return@traced null
            if (!query.movie && (query.season == null || query.episode == null)) return@traced null
            val route = if (query.movie) "movies/$id" else "series/$id"
            val data = catalogue(baseUrl, secret, route) ?: return@traced null
            if (query.movie) movieLinks(data, id) else episodeLinks(data, id, query.season!!, query.episode!!)
        }
    }

    /** The title's data, from the hour's answers or SwiftFlow; null when it has none or could not be read (noted). */
    private suspend fun catalogue(baseUrl: HttpUrl, key: String, route: String): JsonObject? {
        answers[route]?.takeIf { it.first > now() }?.let { return it.second }
        val url = baseUrl.newBuilder().addPathSegments("api/v1/index.php")
            .addQueryParameter("route", route).addQueryParameter("api_key", key).build()
        val answer = fetch(url) ?: return null
        val data = answer.root?.takeIf { (it["success"] as? JsonPrimitive)?.contentOrNull == "true" }?.get("data") as? JsonObject
        if (answers.size >= MAX_CACHED) answers.entries.removeIf { it.value.first <= now() }
        if (answers.size < MAX_CACHED) answers[route] = (now() + TTL_MS) to data
        return data
    }

    /** One player per film (it offers every version itself): VOSTFR when every source is, else the sources' audio. */
    private fun movieLinks(data: JsonObject, id: String): List<SourceLink> {
        val sources = (data["sources"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        if (sources.isEmpty()) return emptyList()
        val languages = sources.map { audioLanguageOf(it.text("language").orEmpty()) }
        val dubbed = languages.filter { it != AudioLanguage.VOSTFR }.filterNotNull().distinct()
        val language = when {
            languages.all { it == AudioLanguage.VOSTFR } -> AudioLanguage.VOSTFR
            dubbed.size > 1 -> AudioLanguage.MULTI
            else -> dubbed.firstOrNull()
        }
        return listOf(SourceLink(name, label(sources.first()), playerUrl("movies", id, null, null), language, format = LinkFormat.Embed))
    }

    private fun episodeLinks(data: JsonObject, id: String, season: Int, episode: Int): List<SourceLink> {
        val seasonData = (data["seasons"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("season").orEmpty().filter(Char::isDigit).toIntOrNull() == season } ?: return emptyList()
        val entry = (seasonData["episodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("episode_number")?.trim()?.toIntOrNull() == episode } ?: return emptyList()
        return listOf(
            SourceLink(name, label(entry), playerUrl("series", id, season, episode), audioLanguageOf(entry.text("language").orEmpty()), format = LinkFormat.Embed),
        )
    }

    /** "1080p · 2.1 GB", without the partner's "Unknown"; the source's name when it says nothing. */
    private fun label(item: JsonObject): String =
        listOfNotNull(item.text("quality"), item.text("size")).map(String::trim).filter { it.isNotEmpty() && it != "Unknown" }
            .joinToString(" · ").ifBlank { name }

    private fun playerUrl(route: String, id: String, season: Int?, episode: Int?): String {
        val baseUrl = base ?: return ""
        return baseUrl.newBuilder().addPathSegments("api/v1/index.php")
            .addQueryParameter("route", "$route/$id/player")
            .apply {
                if (season != null) addQueryParameter("season", season.toString())
                if (episode != null) addQueryParameter("episode", episode.toString())
                addQueryParameter("api_key", key.orEmpty())
            }.build().toString()
    }

    /** SwiftFlow answered: its JSON object, or null for a 404 or an unsuccessful answer. */
    private class Answer(val root: JsonObject?)

    /** The answer at [url], or null when SwiftFlow could not be read (the reason is noted, never the address: it holds the key). */
    private suspend fun fetch(url: HttpUrl): Answer? = withContext(Dispatchers.IO) {
        val trace = siteTrace()
        try {
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            client.newCall(request).execute().use { response ->
                trace?.answer(url, response)
                when {
                    failureOf(response.code) != null -> null
                    // Redirects are not followed (the key would go with them): the API has moved.
                    response.isRedirect -> { trace?.note(SourceResult.HOST_CHANGED); null }
                    response.code == 404 -> Answer(null)
                    !response.isSuccessful -> { trace?.note(SourceResult.NETWORK); null }
                    else -> {
                        val body = response.body?.string()
                        val root = body?.takeIf { it.length <= MAX_RESPONSE }?.trimStart()?.takeIf { it.startsWith("{") }
                            ?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                        if (root == null) { trace?.note(SourceResult.NETWORK); null } else Answer(root)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            trace?.error(error)
            null
        }
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private companion object {
        const val MAX_RESPONSE = 2 * 1024 * 1024
        const val TTL_MS = 60 * 60_000L
        const val MAX_CACHED = 500
        val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "::1")
    }
}
