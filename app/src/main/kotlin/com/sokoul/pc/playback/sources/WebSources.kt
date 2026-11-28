package com.sokoul.pc.playback.sources
import com.sokoul.pc.playback.session.PlayFailureException
import com.sokoul.pc.playback.session.PlayRequest
import com.sokoul.pc.playback.session.PlayVersion
import com.sokoul.pc.playback.session.Readiness
import com.sokoul.pc.playback.session.VersionOrigin
import com.sokoul.pc.playback.ui.label
import com.sokoul.desktop.player.StreamRequest
import com.sokoul.desktop.player.StreamSubtitle
import com.sokoul.iptv.data.debrid.ReleaseName
import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.MediaUrls
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.hostOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/** A playable link a source gave, before it becomes a version. */
data class WebLink(
    val source: String,
    val name: String,
    val url: String,
    val language: AudioLanguage?,
    val hls: Boolean,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<StreamSubtitle> = emptyList(),
    val mediaType: String? = if (hls) "hls" else null,
    val localExtraction: Boolean = false,
    /** The quality the site announces beside the link ("HD", "1080p"), as written. */
    val quality: String? = null,
)

/** The audio a site's label announces: the sources module's rule. */
object WebParse {
    fun languageOf(key: String): AudioLanguage? = audioLanguageOf(key)
}

/** Media acceptance is based on the URL path. */
internal object SourceMedia {
    private fun uri(raw: String): URI? = MediaUrls.parse(raw)

    fun playable(url: String, format: String? = null): Boolean = uri(url) != null && MediaUrls.file(url, format)
    /** The quality a site writes beside a link ("1080p", "4K", "FHD", "HD"); null when it says nothing usable. */
    fun announcedQuality(label: String?): com.sokoul.iptv.domain.VideoQuality? {
        val text = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        ReleaseName.parse(text).quality?.let { return it }
        val words = text.uppercase().split(Regex("[^A-Z0-9]+")).toSet()
        return when {
            words.any { it in setOf("UHD", "4K", "2160P") } -> com.sokoul.iptv.domain.VideoQuality.UHD_4K
            words.any { it in setOf("FHD", "FULLHD", "1080P", "1080") } -> com.sokoul.iptv.domain.VideoQuality.FHD_1080
            words.any { it in setOf("HD", "720P", "720") } -> com.sokoul.iptv.domain.VideoQuality.HD_720
            words.any { it in setOf("SD", "480P", "CAM", "TS") } -> com.sokoul.iptv.domain.VideoQuality.SD
            else -> null
        }
    }
    fun hls(url: String, format: String?): Boolean = MediaUrls.hls(url, format)
    fun type(url: String, format: String?): String? = MediaUrls.type(url, format)
    fun headers(obj: JsonObject): Map<String, String> =
        playerHeaders((obj["headers"] as? JsonObject).orEmpty().mapNotNull { (name, value) -> (value as? JsonPrimitive)?.contentOrNull?.let { name to it } }.toMap())
    /** The headers a player may be given: User-Agent and Referer only, of a sane length and on one line. */
    fun playerHeaders(given: Map<String, String>): Map<String, String> = given.mapNotNull { (name, value) ->
        val key = when (name.lowercase()) { "user-agent" -> "User-Agent"; "referer", "referrer" -> "Referer"; else -> return@mapNotNull null }
        val text = value.takeIf { it.length <= 2048 && it.none { c -> c == '\r' || c == '\n' || c == '\u0000' } } ?: return@mapNotNull null
        key to text
    }.toMap()
    fun subtitles(obj: JsonObject): List<StreamSubtitle> = (obj["subtitles"] as? JsonArray).orEmpty().mapNotNull { value ->
        val sub = value as? JsonObject ?: return@mapNotNull null
        fun text(key: String) = (sub[key] as? JsonPrimitive)?.contentOrNull
        val url = text("url") ?: return@mapNotNull null
        val parsed = uri(url) ?: return@mapNotNull null
        val format = text("format")?.lowercase() ?: parsed.path.substringAfterLast('.', "").lowercase()
        if (format !in setOf("vtt", "srt")) return@mapNotNull null
        if (parsed.path.substringAfterLast('.', "").lowercase() !in setOf("vtt", "srt")) return@mapNotNull null
        StreamSubtitle(url, text("lang")?.takeIf { it.matches(Regex("[a-zA-Z]{2,3}")) } ?: "und", text("label")?.take(80), format, (sub["default"] as? JsonPrimitive)?.contentOrNull == "true")
    }.distinctBy { it.url }.take(8)
}

/** The sites, in the order their versions are listed; a film and an episode do not ask the same ones. */
internal object WebOrder {
    val movie = listOf("PurStream", "FStream", "Cpasmal", "Wiflix", "Coflix", "Omega", "J1F", "SwiftFlow", "KissKH")
    val episode = listOf("PurStream", "FStream", "Cpasmal", "Wiflix", "Coflix", "Omega", "J1F", "SwiftFlow", "VoirDrama", "KissKH")

    fun of(request: PlayRequest): List<String> = when {
        request.kind == "movie" -> movie
        request.season == null || request.episode == null -> emptyList()
        else -> episode
    }
}

/**
 * The versions the web sources give for a title: each site is read by the app itself through the sources module, all
 * at once; one that fails or is slow is simply missing, and the others are listed as they come. [direct] is keyed by
 * the site's name in [WebOrder].
 */
class WebSources(
    private val probe: StreamProbe,
    private val localResolver: NativeEmbedResolver? = null,
    private val direct: Map<String, WebSource> = emptyMap(),
    /** Whether the owner of the account's server lets this device ask a source (SourceAccess); all by default. */
    private val allowed: suspend (String) -> Boolean = { true },
) {
    /** True when some site can be asked. */
    fun configured(): Boolean = direct.isNotEmpty()

    /** One list per source, in the order they answer. */
    suspend fun find(request: PlayRequest, onSource: suspend (List<PlayVersion>) -> Unit) {
        val sites = WebOrder.of(request).mapNotNull { name -> direct[name]?.let { name to it } }.filter { allowed(it.first) }
        coroutineScope {
            sites.map { (name, site) ->
                async {
                    val versions = runCatching { withTimeoutOrNull(SOURCE_MS) { read(site, name, request) } }
                        .getOrElse { if (it is CancellationException) throw it else null }.orEmpty()
                    if (versions.isNotEmpty()) onSource(versions)
                }
            }.awaitAll()
        }
    }

    /** A site's typed links as versions; null when the site could not be read, empty when it has nothing. */
    private suspend fun read(source: WebSource, site: String, request: PlayRequest): List<PlayVersion>? {
        val result = source.find(SourceQuery(if (request.kind == "movie") "movie" else "tv", request.tmdbId, request.season, request.episode))
        val name = site.lowercase()
        return when (result) {
            is SourceResult.Unavailable -> null.also { com.sokoul.pc.playback.session.StartClock.note("$name read by the app: ${result.reason}") }
            SourceResult.NotFound -> emptyList<PlayVersion>().also { com.sokoul.pc.playback.session.StartClock.note("$name read by the app: not found") }
            is SourceResult.Found -> {
                val links = result.links.mapNotNull(::webLink).distinctBy { it.url }
                val dropped = result.links.size - links.size
                com.sokoul.pc.playback.session.StartClock.note("$name read by the app: ${links.size} links${if (dropped > 0) ", $dropped no player here can read" else ""}")
                links.mapIndexed { i, link -> version(link, i, request) }
            }
        }
    }

    /** A player page only when the local extractor can read it, a media link only when [SourceMedia] accepts it. */
    private fun webLink(link: SourceLink): WebLink? = when (link.format) {
        // A page only the web client can frame; the apps' players need the media itself.
        LinkFormat.Frame -> null
        LinkFormat.Embed -> link.takeIf { localResolver != null && NativeEmbedResolver.supported(it.url) }
            ?.let { WebLink(it.source, it.name, it.url, it.language, false, localExtraction = true, quality = it.quality) }
        LinkFormat.Hls, LinkFormat.File -> {
            val hls = link.format == LinkFormat.Hls
            link.takeIf { SourceMedia.playable(it.url, if (hls) "hls" else null) }?.let {
                WebLink(it.source, it.name, it.url, it.language, hls, SourceMedia.playerHeaders(it.headers),
                    mediaType = if (hls) "hls" else MediaUrls.type(it.url, null), quality = it.quality)
            }
        }
    }

    private fun version(link: WebLink, index: Int, request: PlayRequest): PlayVersion {
        val release = ReleaseName.parse(link.name)
        val host = runCatching { URI(link.url).host }.getOrNull()
        val referrer = link.headers["Referer"] ?: REFERRERS[link.source]
        // The CDN sees the app itself: a browser's User-Agent, as the site's own player sends
        // (PurStream's CDN answers 403 to OkHttp's).
        val userAgent = link.headers["User-Agent"] ?: BROWSER_USER_AGENT
        return PlayVersion(
            key = "web-${link.source.lowercase()}-$index-${link.url.hashCode().toUInt()}", origin = VersionOrigin.Web,
            name = "${link.source} · ${link.name}", language = link.language, quality = release.quality ?: SourceMedia.announcedQuality(link.quality), hdr = release.hdr,
            // A link is not tested before it is chosen: Likely keeps it after what Real-Debrid has ready, before the unknown.
            readiness = Readiness.Likely, providerHost = host, ripRank = WEB_RIP_RANK,
            announcedAudio = release.audio,
            foreignDub = release.dub,
            open = { _, _ ->
                if (link.localExtraction) return@PlayVersion localResolver!!.resolve(link.url, request.title)
                failureOf(probe.check(link.url, userAgent, referrer), request.kind == "movie")?.let { throw PlayFailureException(it) }
                StreamRequest(link.url, userAgent, referrer, request.title, live = false, mediaType = link.mediaType, externalSubtitles = link.subtitles)
            },
        )
    }

    private companion object {
        /** A source slower than this is left out: the others must not wait for it. */
        const val SOURCE_MS = 20_000L
        const val WEB_RIP_RANK = 3
        /**
         * The CDN of PurStream refuses a request without the site as Referer. The source
         * gives the site of the day; this one is only for an answer without it.
         */
        val REFERRERS = mapOf("PurStream" to "https://purstream.gg/")
        const val BROWSER_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
    }
}

/** Cancel source HTTP work when a newer title/episode replaces this search. */
internal suspend fun okhttp3.Call.awaitSourceResponse(): okhttp3.Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : okhttp3.Callback {
        override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
            if (continuation.isActive) continuation.resumeWith(Result.failure(e))
        }
        override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
            if (continuation.isActive) continuation.resume(response) { _, value, _ -> value.close() } else response.close()
        }
    })
}
