package com.sokoul.sources.kisskh

import com.sokoul.sources.LinkFormat
import com.sokoul.sources.MediaUrls
import com.sokoul.sources.SourceLink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** What KissKH's answers mean, without the network: title match, episode pick, kkey, the stream link. */
internal object KissKHSite {
    const val MAX_QUERIES = 3
    const val MATCH_THRESHOLD = 0.85

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The search result that is this work: same kind, closest title, at least [MATCH_THRESHOLD] alike. */
    fun matchBest(results: JsonArray, titles: List<String>, kind: String): Int? {
        val normalizedTitles = titles.map(::normalizeTitle).filter { it.isNotEmpty() }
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
            val withoutArticle = normalizedResult.removePrefix("the ").removePrefix("a ").removePrefix("an ")
            val score = normalizedTitles.maxOfOrNull { maxOf(similarity(it, normalizedResult), similarity(it, withoutArticle)) } ?: 0.0
            if (score > bestScore) { bestScore = score; bestId = id }
        }
        return if (bestScore >= MATCH_THRESHOLD) bestId else null
    }

    /** The episode's id in a drama answer: [episode] by its number, or the only/first one for a film (null). */
    fun episodeId(drama: JsonObject, episode: Int?): Int? {
        val episodes = drama["episodes"] as? JsonArray ?: return null
        val target = if (episode == null) episodes.firstOrNull()
        else episodes.firstOrNull { e -> ((e as? JsonObject)?.get("number") as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() == episode.toDouble() }
        return ((target as? JsonObject)?.get("id") as? JsonPrimitive)?.intOrNull
    }

    /** The stream in an episode answer, an http(s) address or nothing. */
    fun mediaUrl(body: String): String? {
        val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val video = (obj["Video"] as? JsonPrimitive)?.contentOrNull?.trim() ?: return null
        return video.takeIf { MediaUrls.parse(it) != null }
    }

    /** KissKH's CDN answers only with the site as Referer/Origin, so the link carries them to the player. */
    fun link(source: String, mediaUrl: String, providerBase: String): SourceLink {
        val origin = providerBase.trimEnd('/')
        val format = if (MediaUrls.hls(mediaUrl, null)) LinkFormat.Hls else LinkFormat.File
        return SourceLink(source, source, mediaUrl, null, null, format, mapOf("Referer" to "$origin/", "Origin" to origin))
    }

    fun normalizeTitle(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "").lowercase()
        .replace(Regex("[\\p{Punct}\\p{S}]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun similarity(a: String, b: String): Double {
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
        return (max - dp[b.length][a.length]).toDouble() / max
    }

    // ---- kkey, as API/Mainapi/services/kisskh/kkey.js computes it ----

    /**
     * JavaScript's `hash = (hash << 5) - hash + c`: only the shift wraps to 32 bits; the subtraction and addition are
     * done on doubles, so the result can leave the Int range. A Kotlin Int would wrap it and give another kkey.
     */
    fun jsHashCode(value: String): Long {
        var hash = 0L
        for (c in value) hash = (hash.toInt() shl 5).toLong() - hash + c.code
        return hash
    }

    fun canonicalPayload(contextId: String, episodeId: Int): String {
        val fields = mutableListOf(
            "", episodeId.toString(), "", FIXED_MARKER, APP_VERSION, contextId,
            PLATFORM_VERSION.toString(),
            ENV_FIELDS[0].take(48), ENV_FIELDS[1].lowercase().take(48), ENV_FIELDS[2].take(48),
            ENV_FIELDS[3], ENV_FIELDS[4], ENV_FIELDS[5], "00", "",
        )
        fields.add(1, jsHashCode(fields.joinToString("|")).toString())
        return fields.joinToString("|")
    }

    /** The kkey for [context] ("episode" or "sub"), uppercase hex of the expected length, or null. */
    fun computeKkey(context: String, episodeId: Int): String? {
        if (episodeId <= 0) return null
        val (contextId, expectedLength) = when (context) {
            "episode" -> EPISODE_CONTEXT_ID to EPISODE_EXPECTED_LEN
            "sub" -> SUB_CONTEXT_ID to SUB_EXPECTED_LEN
            else -> return null
        }
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(hexToBytes(KEY_HEX), "AES"), IvParameterSpec(hexToBytes(IV_HEX)))
            val encrypted = cipher.doFinal(canonicalPayload(contextId, episodeId).toByteArray(Charsets.UTF_8))
            encrypted.joinToString("") { "%02X".format(it) }.takeIf { it.length == expectedLength }
        } catch (_: Exception) { null }
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> ((Character.digit(hex[2 * i], 16) shl 4) + Character.digit(hex[2 * i + 1], 16)).toByte() }

    private const val KEY_HEX = "4f6bdaa39e2f8cb07f5e722d9edef314"
    private const val IV_HEX = "01504af356e619cf2e42bba68c3f70f9"
    private const val FIXED_MARKER = "mg3c3b04ba"
    private const val APP_VERSION = "2.8.10"
    private const val PLATFORM_VERSION = 4830201
    private val ENV_FIELDS = listOf("kisskh", "kisskh", "kisskh", "kisskh", "kisskh", "kisskh")
    private const val EPISODE_CONTEXT_ID = "62f176f3bb1b5b8e70e39932ad34a0c7"
    private const val EPISODE_EXPECTED_LEN = 256
    private const val SUB_CONTEXT_ID = "VgV52sWhwvBSf8BsM3BRY9weWiiCbtGp"
    private const val SUB_EXPECTED_LEN = 256
}
