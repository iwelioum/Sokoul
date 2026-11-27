package com.sokoul.sources.kisskh

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.CatalogueDns
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.MediaUrls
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * KissKH read by the app: search drama by title, match by TMDB, resolve episode with kkey, stream URL.
 * The kkey is AES-128-CBC encrypted with the approved algorithm constants from the KissKH bundle.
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
        val dramaId = drama(query) ?: return null
        val drama = getDrama(dramaId) ?: return null
        val episodes = (drama["episodes"] as? JsonArray) ?: return null

        val targetEp = if (query.movie) {
            episodes.firstOrNull()
        } else {
            episodes.firstOrNull { e ->
                (e as? JsonObject)?.get("number")?.let { it as? JsonPrimitive }?.intOrNull == query.episode
            }
        } as? JsonObject ?: return null

        val episodeId = targetEp["id"]?.let { it as? JsonPrimitive }?.intOrNull ?: return null
        val kkey = computeKkey("episode", episodeId) ?: return null
        val mediaUrl = getEpisodeMedia(episodeId, kkey) ?: return null

        val format = if (MediaUrls.hls(mediaUrl, null)) LinkFormat.Hls else LinkFormat.File
        return listOf(SourceLink(name, name, mediaUrl, null, null, format))
    }

    private suspend fun drama(query: SourceQuery): Int? {
        val key = "${query.kind}:${query.tmdbId}"
        cache[key]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second.takeIf { v -> v > 0 } }

        val en = tmdb(if (query.movie) "movie" else "tv", query.tmdbId, "en-US")
        val fr = tmdb(if (query.movie) "movie" else "tv", query.tmdbId, "fr-FR")
        val titles = listOfNotNull(fr?.title, en?.title, en?.originalTitle).distinct()
        if (titles.isEmpty()) return null

        var bestId: Int? = null
        for (title in titles) {
            val results = search(title) ?: continue
            val matched = matchBest(results, titles, query.kind)
            if (matched != null) { bestId = matched; break }
        }

        cache[key] = (System.currentTimeMillis() + if (bestId != null) DAY_MS else HOUR_MS) to (bestId ?: -1)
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
        val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        return (obj["Video"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("http") }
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

    // ---- Title matching ----

    private fun matchBest(results: JsonArray, titles: List<String>, kind: String): Int? {
        val normalizedTitles = titles.map(::normalizeTitle)
        var bestId: Int? = null
        var bestScore = 0.0
        for (item in results) {
            val obj = item as? JsonObject ?: continue
            val id = (obj["id"] as? JsonPrimitive)?.intOrNull ?: continue
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull ?: continue
            val normalizedResult = normalizeTitle(title)
            if (normalizedResult.isEmpty()) continue
            val type = (obj["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()?.trim()
            if (kind == "movie" && type == "tvseries") continue
            if (kind == "tv" && type == "movie") continue

            var score = 0.0
            for (nt in normalizedTitles) {
                val sim = similarity(nt, normalizedResult)
                if (sim > score) score = sim
                val withoutArticle = normalizedResult.removePrefix("the ").removePrefix("a ").removePrefix("an ")
                val sim2 = similarity(nt, withoutArticle)
                if (sim2 > score) score = sim2
            }
            if (score > bestScore) { bestScore = score; bestId = id }
        }
        return if (bestScore >= MATCH_THRESHOLD) bestId else null
    }

    private fun normalizeTitle(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "").lowercase()
        .replace(Regex("[\\p{Punct}\\p{S}]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val dp = Array(b.length + 1) { IntArray(a.length + 1) }
        for (i in 0..b.length) dp[i][0] = i
        for (j in 0..a.length) dp[0][j] = j
        for (i in 1..b.length) for (j in 1..a.length) {
            dp[i][j] = if (b[i - 1] == a[j - 1]) dp[i - 1][j - 1]
            else minOf(dp[i - 1][j - 1], dp[i][j - 1], dp[i - 1][j]) + 1
        }
        val max = maxOf(a.length, b.length)
        return if (max == 0) 1.0 else (max - dp[b.length][a.length]).toDouble() / max
    }

    // ---- kkey computation ----

    private fun jsHashCode(value: String): Int {
        var hash = 0
        for (c in value) hash = (hash shl 5) - hash + c.code
        return hash
    }

    private fun computeKkey(context: String, episodeId: Int): String? {
        val contextId = if (context == "episode") EPISODE_CONTEXT_ID else SUB_CONTEXT_ID
        val expectedLength = if (context == "episode") EPISODE_EXPECTED_LEN else SUB_EXPECTED_LEN

        val fields = mutableListOf(
            "", episodeId.toString(), "", FIXED_MARKER, APP_VERSION, contextId,
            PLATFORM_VERSION.toString(),
            ENV_FIELDS[0].take(48), ENV_FIELDS[1].take(48).lowercase(), ENV_FIELDS[2].take(48),
            ENV_FIELDS[3], ENV_FIELDS[4], ENV_FIELDS[5], "00", "",
        )
        val seed = fields.joinToString("|")
        fields.add(1, jsHashCode(seed).toString())
        val payload = fields.joinToString("|")

        return try {
            val keyBytes = hexToBytes(KEY_HEX)
            val ivBytes = hexToBytes(IV_HEX)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
            val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
            val hex = encrypted.joinToString("") { "%02X".format(it) }
            if (hex.length != expectedLength) null else hex
        } catch (_: Exception) { null }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length
        val data = ByteArray(len / 2)
        for (i in 0 until len step 2) data[i / 2] = ((Character.digit(hex[i], 16) shl 4) + Character.digit(hex[i + 1], 16)).toByte()
        return data
    }

    private companion object {
        const val HOUR_MS = 60 * 60_000L
        const val DAY_MS = 24 * HOUR_MS
        const val MATCH_THRESHOLD = 0.85
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        const val KEY_HEX = "4f6bdaa39e2f8cb07f5e722d9edef314"
        const val IV_HEX = "01504af356e619cf2e42bba68c3f70f9"
        const val FIXED_MARKER = "mg3c3b04ba"
        const val APP_VERSION = "2.8.10"
        const val PLATFORM_VERSION = 4830201
        val ENV_FIELDS = listOf("kisskh", "kisskh", "kisskh", "kisskh", "kisskh", "kisskh")
        const val EPISODE_CONTEXT_ID = "62f176f3bb1b5b8e70e39932ad34a0c7"
        const val EPISODE_EXPECTED_LEN = 256
        const val SUB_CONTEXT_ID = "VgV52sWhwvBSf8BsM3BRY9weWiiCbtGp"
        const val SUB_EXPECTED_LEN = 256
    }
}
