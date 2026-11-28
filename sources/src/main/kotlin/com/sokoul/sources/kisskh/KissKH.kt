package com.sokoul.sources.kisskh

import com.sokoul.iptv.data.net.TmdbClient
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * KissKH: the episode is found through the site's own catalogue API (search, then the drama's episode list). It gives
 * two versions: the episode's media from the site's player API (a direct HLS or MP4 link, for every client), and the
 * player its developer provides for KissKH episodes ([embed]`/kisskh/<episode id>`), a [LinkFormat.Frame] that only
 * the web client shows.
 *
 * Some providers answer a blocking address for the site's name (a certificate for another name follows, seen as a
 * network failure): the public constructor resolves the site through [com.sokoul.sources.CatalogueDns] unless the
 * caller passes another resolver ([dns]); the test constructor keeps the client's own.
 */
class KissKH private constructor(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    site: String,
    embed: String,
    private val algorithmProvider: suspend () -> KissKHAlgorithm?,
    private val verifyBundle: Boolean,
    dns: Dns?,
) : WebSource {
    constructor(
        http: OkHttpClient,
        tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
        site: String = "https://kisskh.do",
        embed: String = EMBED,
        // As Coflix and FStream: the catalogue resolver by default, so the PC and TV apps reach the site too.
        dns: Dns? = com.sokoul.sources.CatalogueDns(http),
    ) : this(http, tmdb, site, embed, { KissKHApprovedAlgorithm.current }, true, dns)

    internal constructor(
        http: OkHttpClient,
        tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
        site: String,
        embed: String,
        algorithm: KissKHAlgorithm,
        dns: Dns? = null,
    ) : this(http, tmdb, site, embed, { algorithm }, false, dns)

    override val name = "KissKH"
    private val client = http.newBuilder().let { builder -> if (dns != null) builder.dns(dns) else builder }.callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private val base = site.toHttpUrlOrNull()?.takeIf {
        it.encodedPath == "/" && (it.scheme == "https" ||
            (it.scheme == "http" && it.host in setOf("localhost", "127.0.0.1", "[::1]")))
    }
        ?: error("Invalid KissKH site")
    private val player = embed.toHttpUrlOrNull()?.takeIf { it.scheme == "https" && it.encodedPath == "/" && it.query == null }
        ?: error("Invalid KissKH player")
    private val bundleMutex = Mutex()
    @Volatile private var bundleCheckedAt = 0L
    @Volatile private var bundleApproved = false

    override suspend fun find(query: SourceQuery): SourceResult = traced {
        val season = if (query.movie) 0 else query.season ?: return@traced null
        val episode = if (query.movie) 1 else query.episode ?: return@traced null
        val kind = if (query.movie) "movie" else "tv"
        val details = tmdb(kind, query.tmdbId, "fr-FR") ?: tmdb(kind, query.tmdbId, "en-US") ?: return@traced null
        val expectedYear = details.year
        val titles = listOfNotNull(details.title, details.originalTitle).distinct()
        val searchTitles = buildList {
            if (!query.movie && season > 0) titles.forEach { add("$it Season $season") }
            addAll(titles)
        }.distinct()
        val candidates = linkedMapOf<Int, Candidate>()
        for (title in searchTitles) {
            // A refusal ends the search: asking again with another title would only repeat a refused request.
            if (siteTrace()?.failure == SourceResult.BLOCKED) return@traced null
            // The first title that yields a match is enough; further searches would only add requests to the site.
            if (candidates.isNotEmpty()) break
            val results = search(title) ?: continue
            results.forEach { candidate ->
                val score = titles.maxOfOrNull { KissKHSite.titleScore(it, candidate.title) } ?: 0.0
                val candidateYear = candidate.year
                // A later season's listing carries its own year: the work's first year only judges a film or a first season.
                val yearChecked = query.movie || season <= 1
                // A listing without a season tag is the work's first season ("Arcane (Dub)" beside "Arcane Season 2 (Dub)").
                val seasonMatches = query.movie || season == 0 || (candidate.season ?: 1) == season
                if (score >= TITLE_MATCH_MIN && seasonMatches &&
                    (!yearChecked || candidateYear == null || expectedYear == null || kotlin.math.abs(candidateYear - expectedYear) <= 2)
                ) {
                    candidates[candidate.id] = candidate.copy(score = score)
                }
            }
        }
        // The original audio (subtitled) before a dub of the same work.
        val ranked = candidates.values.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.dub }).take(MAX_CANDIDATES)
        if (ranked.isEmpty()) return@traced null

        val selected = ranked.firstNotNullOfOrNull { candidate ->
            val drama = getDrama(candidate.id) ?: return@firstNotNullOfOrNull null
            val episodes = drama["episodes"] as? JsonArray ?: return@firstNotNullOfOrNull null
            val normalized = if (query.movie && episodes.size == 1 && episodes.first().episodeNumber() == 0) 1 else episode
            val matching = episodes.firstOrNull { entry ->
                entry.episodeId() != null && entry.episodeNumber() == normalized
            } ?: return@firstNotNullOfOrNull null
            matching.episodeId()
        } ?: return@traced null

        val links = mutableListOf<SourceLink>()
        directLink(selected)?.let(links::add)
        val frame = player.newBuilder().addPathSegment("kisskh").addPathSegment(selected.toString()).build()
        links += SourceLink(name, player.host, frame.toString(), audioLanguageOf(""), format = LinkFormat.Frame)
        links
    }

    /** The episode's media from the site's player API, or null when the site's code changed or it refused. */
    private suspend fun directLink(episodeId: Int): SourceLink? {
        if (verifyBundle && !approvedBundle()) return null
        val algorithm = algorithmProvider() ?: return null
        val episodePlayer = getEpisode(episodeId, algorithm) ?: return null
        val media = episodePlayer["Video"]?.jsonPrimitive?.contentOrNull?.let(::validateMediaUrl) ?: return null
        val host = hostOf(media.toString()) ?: return null
        val format = if (media.encodedPath.endsWith(".mp4", true)) LinkFormat.File else LinkFormat.Hls
        return SourceLink(name, host, media.toString(), audioLanguageOf(""), format = format)
    }

    private suspend fun approvedBundle(): Boolean = bundleMutex.withLock {
        if (System.currentTimeMillis() - bundleCheckedAt < BUNDLE_CHECK_TTL_MS) return@withLock bundleApproved
        val bundle = request(base.newBuilder().addPathSegments(BUNDLE_PATH).build(), accept = "application/javascript")
        val module = request(base.newBuilder().addPathSegments("common.js").addQueryParameter("v", MODULE_VERSION).build(), accept = "application/javascript")
        bundleCheckedAt = System.currentTimeMillis()
        bundleApproved = bundle != null && module != null && sha256(bundle) == APPROVED_BUNDLE_SHA256 && sha256(module) == APPROVED_MODULE_SHA256
        bundleApproved
    }

    private suspend fun getEpisode(id: Int, algorithm: KissKHAlgorithm): JsonObject? {
        val key = runCatching { KissKHSite.computeKkey(id, algorithm) }.getOrNull() ?: return null
        val url = base.newBuilder().addPathSegments("api/DramaList/Episode/$id.png")
            .addQueryParameter("err", "false").addQueryParameter("ts", "null")
            .addQueryParameter("time", "null").addQueryParameter("kkey", key).build()
        return request(url, accept = "application/json")?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
    }

    private fun validateMediaUrl(raw: String): HttpUrl? {
        if (raw.length > MAX_MEDIA_URL_LENGTH || raw.any { it.isISOControl() }) return null
        val url = raw.toHttpUrlOrNull() ?: return null
        return url.takeIf {
            it.scheme == "https" && it.host != base.host && it.username.isEmpty() && it.password.isEmpty() &&
                it.fragment == null && it.encodedPath.length <= 2048
        }
    }

    private suspend fun search(title: String): List<Candidate>? {
        val url = base.newBuilder().addPathSegments("api/DramaList/Search")
            .addQueryParameter("q", title).addQueryParameter("type", "0").build()
        val body = request(url, accept = "application/json") ?: return null
        val rows = runCatching { Json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return null
        return rows.mapNotNull { item ->
            val json = item as? JsonObject ?: return@mapNotNull null
            val id = json.int("id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val titleText = json.string("title") ?: json.string("dramaName") ?: return@mapNotNull null
            val title = Jsoup.parse("<x>$titleText</x>").text()
            Candidate(
                id, title, json.int("year") ?: KissKHSite.yearOf(title), json.int("season") ?: KissKHSite.seasonOf(title),
                dub = KissKHSite.isDub(title),
            )
        }
    }

    private suspend fun getDrama(id: Int): JsonObject? {
        val url = base.newBuilder().addPathSegments("api/DramaList/Drama/$id")
            .addQueryParameter("isq", "false").build()
        return request(url, accept = "application/json")?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
    }

    private suspend fun request(url: HttpUrl, accept: String): String? = withContext(Dispatchers.IO) {
        try {
            var current = url
            repeat(MAX_REDIRECTS + 1) { index ->
                val allowedScheme = current.scheme == "https" || (base.scheme == "http" && current.scheme == "http")
                if (!allowedScheme || current.host != base.host || current.port != base.port) {
                    siteTrace()?.note(SourceResult.HOST_CHANGED)
                    return@withContext null
                }
                val request = Request.Builder().url(current)
                    .header("Accept", accept)
                    .header("Accept-Encoding", "identity")
                    .header("Referer", base.toString())
                    .header("User-Agent", USER_AGENT)
                    .build()
                client.newCall(request).execute().use { response ->
                    siteTrace()?.answer(current, response)
                    if (response.code in setOf(401, 403, 429, 503)) siteTrace()?.note(SourceResult.BLOCKED)
                    if (response.isRedirect) {
                        if (index == MAX_REDIRECTS) {
                            siteTrace()?.note(SourceResult.HOST_CHANGED)
                            return@withContext null
                        }
                        val location = response.header("Location") ?: return@withContext null
                        current = current.resolve(location) ?: return@withContext null
                        return@use ""
                    }
                    if (!response.isSuccessful) return@withContext null
                    val contentType = response.header("Content-Type").orEmpty()
                    if (contentType.contains("text/html", true)) {
                        val bytes = response.body?.let(::boundedBody) ?: return@withContext null
                        val html = bytes.toString(Charsets.UTF_8)
                        if (CHALLENGE.containsMatchIn(html)) siteTrace()?.note(SourceResult.BLOCKED)
                        return@withContext null
                    }
                    val bytes = response.body?.let(::boundedBody) ?: return@withContext null
                    bytes.toString(Charsets.UTF_8)
                }.let { result -> if (result.isNotEmpty()) return@withContext result }
            }
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            siteTrace()?.error(error)
            null
        }
    }

    private fun boundedBody(body: okhttp3.ResponseBody): ByteArray? {
        if (body.contentLength() > MAX_BODY_BYTES) return null
        return body.byteStream().use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_BODY_BYTES) return null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    private data class Candidate(
        val id: Int,
        val title: String,
        val year: Int?,
        val season: Int?,
        val dub: Boolean = false,
        val score: Double = 0.0,
    )

    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    /** The episode's number; the site sends it as a decimal ("number": 9.0), and a fractional one (a special) is none. */
    private fun JsonElement.episodeNumber(): Int? {
        val number = (this as? JsonObject)?.get("number") as? JsonPrimitive ?: return null
        number.intOrNull?.let { return it }
        val decimal = number.doubleOrNull ?: return null
        return decimal.takeIf { it >= 0.0 && it <= 100_000.0 && it % 1.0 == 0.0 }?.toInt()
    }
    private fun JsonElement.episodeId(): Int? = (this as? JsonObject)?.get("id")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }

    companion object {
        /** The KissKH player's address, as its developer documents it. */
        const val EMBED = "https://2ivdeo.buzz"
        private const val USER_AGENT = "Sokoul-KissKH-Integration/1.0"
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024
        private const val MAX_CANDIDATES = 8
        private const val MAX_REDIRECTS = 3
        private const val TITLE_MATCH_MIN = 0.68
        private const val BUNDLE_PATH = "502.33bac7b53e9897b8.js"
        private const val MODULE_VERSION = "9082123"
        private const val MAX_MEDIA_URL_LENGTH = 8192
        private const val BUNDLE_CHECK_TTL_MS = 15 * 60 * 1000L
        private const val APPROVED_BUNDLE_SHA256 = "85b3dba9a8bf81abd48cbdd7d6d44e33a418c57830acac7f53f2c0211660d501"
        private const val APPROVED_MODULE_SHA256 = "cffbf97c8caa4e2663dc800c50fb19a7459d4f74bfa215789160371b996aad27"
        private fun sha256(data: String): String = MessageDigest.getInstance("SHA-256")
            .digest(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        private val CHALLENGE = Regex("cf-chl-|just a moment|verify you are human|access denied", RegexOption.IGNORE_CASE)
    }
}

internal data class KissKHAlgorithm(
    val keyHex: String,
    val ivHex: String,
    val fixedMarker: String,
    val appVersion: String,
    val platformVersion: Int,
    val contextId: String,
    val environmentFields: List<String>,
)

internal object KissKHApprovedAlgorithm {
    val current = KissKHAlgorithm(
        keyHex = "4f6bdaa39e2f8cb07f5e722d9edef314",
        ivHex = "01504af356e619cf2e42bba68c3f70f9",
        fixedMarker = "mg3c3b04ba",
        appVersion = "2.8.10",
        platformVersion = 4830201,
        contextId = "62f176f3bb1b5b8e70e39932ad34a0c7",
        environmentFields = listOf("kisskh", "kisskh", "kisskh", "kisskh", "kisskh", "kisskh"),
    )
}

internal object KissKHSite {
    fun computeKkey(episodeId: Int, algorithm: KissKHAlgorithm): String {
        require(episodeId > 0 && algorithm.keyHex.matches(Regex("[0-9a-fA-F]{32}")) && algorithm.ivHex.matches(Regex("[0-9a-fA-F]{32}")))
        require(algorithm.fixedMarker == "mg3c3b04ba" && algorithm.environmentFields.size == 6)
        val fields = listOf(
            "", episodeId.toString(), "", algorithm.fixedMarker, algorithm.appVersion, algorithm.contextId,
            algorithm.platformVersion.toString(), algorithm.environmentFields[0].take(48),
            algorithm.environmentFields[1].lowercase().take(48), algorithm.environmentFields[2].take(48),
            algorithm.environmentFields[3], algorithm.environmentFields[4], algorithm.environmentFields[5], "00", "",
        )
        val seed = fields.joinToString("|")
        var hash = 0
        seed.forEach { hash = hash * 31 + it.code }
        val payload = (fields.toMutableList().apply { add(1, hash.toString()) }).joinToString("|")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val key = SecretKeySpec(algorithm.keyHex.hexBytes(), "AES")
        val iv = IvParameterSpec(algorithm.ivHex.hexBytes())
        cipher.init(Cipher.ENCRYPT_MODE, key, iv)
        return cipher.doFinal(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }
            .also { require(it.length == 256) }
    }

    private val SEASON_TAG = Regex("\\bseason\\s+(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val YEAR_TAG = Regex("\\((19\\d{2}|20\\d{2})\\)")
    private val VERSION_TAG = Regex("\\((?:dub|dubbed|sub|subbed|uncut|uncensored)\\)", RegexOption.IGNORE_CASE)
    private val DUB_TAG = Regex("\\((?:dub|dubbed)\\)", RegexOption.IGNORE_CASE)

    /** The season a listing names ("Bloody Game Season 2" gives 2), or null when it names none. */
    fun seasonOf(title: String): Int? = SEASON_TAG.find(title)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

    /** The year a listing carries in brackets ("Bloody Game (2021)" gives 2021). */
    fun yearOf(title: String): Int? = YEAR_TAG.find(title)?.groupValues?.get(1)?.toIntOrNull()

    /** Whether the listing is a dubbed version ("Arcane (Dub)"). */
    fun isDub(title: String): Boolean = DUB_TAG.containsMatchIn(title)

    /**
     * How well [listed] names the work called [expected]: the best of its names (a listing is often "English name -
     * original name"), each without its version and year tags; [similarity] already leaves the season tag out.
     */
    fun titleScore(expected: String, listed: String): Double {
        val clean = listed.replace(VERSION_TAG, " ").replace(YEAR_TAG, " ").replace(Regex("\\s+"), " ").trim()
        val names = (listOf(clean) + clean.split(" - ")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        // Close names with another number are another work: "Vice Versa" is not "Vice-versa 2", nor Part One Part Two.
        return names.filter { sequelNumbers(it) == sequelNumbers(expected) }.maxOfOrNull { similarity(expected, it) } ?: 0.0
    }

    /** The numbers a name carries, digits or words ("Part Two", "Deuxième partie"), season tags left out. */
    fun sequelNumbers(name: String): Set<Int> = normalized(name).split(' ').mapNotNull { word ->
        word.toIntOrNull() ?: NUMBER_WORDS[word]
    }.toSet()

    private fun normalized(value: String) = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("\\bseason\\s+\\d+\\b|\\bs\\d+\\b", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("[^a-z0-9]+"), " ").trim()

    private val NUMBER_WORDS = mapOf(
        "one" to 1, "first" to 1, "premier" to 1, "premiere" to 1,
        "two" to 2, "second" to 2, "seconde" to 2, "deuxieme" to 2, "ii" to 2,
        "three" to 3, "third" to 3, "troisieme" to 3, "iii" to 3,
        "four" to 4, "fourth" to 4, "quatrieme" to 4, "iv" to 4,
    )

    fun similarity(left: String, right: String): Double {
        val a = normalized(left); val b = normalized(right)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val previous = IntArray(b.length + 1) { it }; val current = IntArray(b.length + 1)
        for (i in a.indices) {
            current[0] = i + 1
            for (j in b.indices) current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
            current.copyInto(previous)
        }
        return 1.0 - previous[b.length].toDouble() / maxOf(a.length, b.length)
    }

    private fun String.hexBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
