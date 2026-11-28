package com.sokoul.sources.hosts

import com.sokoul.sources.LinkFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl

/**
 * StreamWish, branded StreamHG, as `wishonly.site` (Coflix's "Wish" reader): a packed jwplayer setup at
 * `<origin>/e/<id>` whose `links` object names several HLS masters, not all of which answer (see HOSTS.md).
 *
 * The uploader limits embedding to partner sites, checked by the Referer: [partner] is the page that frames the player
 * on Coflix (its lecteurvideo list), the Referer a browser sends there.
 */
class StreamWish(
    private val fetcher: PageFetcher,
    private val partner: String = "https://lecteurvideo.com/",
) : HostExtractor {
    override val host = "StreamWish"

    override fun handles(url: HttpUrl): Boolean = HostUrls.registrable(url) in DOMAINS

    override suspend fun extract(embedUrl: HttpUrl): HostResult = hostResult {
        val id = embedUrl.pathSegments.lastOrNull { it.isNotEmpty() }?.removeSuffix(".html")?.removePrefix("embed-")
            ?.takeIf { fileCode.matches(it) } ?: fail(HostFailure.Unsupported)
        val asked = mapOf("User-Agent" to BROWSER_UA, "Accept" to "text/html,*/*", "Referer" to partner)
        // `/d/<id>` is the download page ("Downloads disabled"): the player is always `/e/<id>`.
        val page = fetcher.get(embedUrl.newBuilder().encodedPath("/e/$id").query(null).fragment(null).build(), asked)
        if (gone.containsMatchIn(page.text)) fail(HostFailure.Removed)
        if (restricted.containsMatchIn(page.text)) fail(HostFailure.Blocked)
        val texts = PackedScript.unpackAll(page.text) + page.text
        val candidates = texts.flatMap { mastersIn(it, page.url) }.distinct()
        if (candidates.isEmpty()) fail(HostFailure.NotFound)
        val site = HostUrls.originOf(page.url)
        val playback = mapOf("Referer" to "$site/", "Origin" to site, "User-Agent" to BROWSER_UA)
        // Each master is asked once: one may answer an empty page or time out while another plays (2026-11-27).
        var failure: HostFailure? = null
        for (master in candidates.take(MAX_TRIES)) {
            val answer = try {
                fetcher.get(master, playback)
            } catch (e: HostError) {
                if (failure == null) failure = e.reason
                continue
            }
            if (answer.text.trimStart().startsWith("#EXTM3U")) return@hostResult media(master.toString(), playback, LinkFormat.Hls)
        }
        fail(failure ?: HostFailure.NotFound)
    }

    /** The `links` masters in the player's own order (`hls4`, then `hls2`, then `hls3`), then any written `.m3u8`. */
    private fun mastersIn(text: String, page: HttpUrl): List<HttpUrl> {
        val links = linksObject.find(text)?.groupValues?.get(1)?.let { raw ->
            runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        }
        val listed = PREFERRED.mapNotNull { key -> (links?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content }
        val written = listOfNotNull(MediaText.firstSourceFile(text)) + MediaText.quotedPlaylists(text)
        return (listed + written).asSequence()
            .map(MediaText::clean)
            .filter(MediaText::isPlaylist)
            .mapNotNull { raw -> if (raw.startsWith("//")) null else page.resolve(raw)?.takeIf { it.scheme == "https" || it.host == page.host } }
            .filter { HostUrls.parseMedia(it.toString()) != null }
            .toList()
    }

    private companion object {
        val DOMAINS = setOf("wishonly.site")
        val PREFERRED = listOf("hls4", "hls2", "hls3")
        const val MAX_TRIES = 3
        val fileCode = Regex("[0-9A-Za-z]{6,32}")
        val gone = Regex("""no longer available|has been deleted|No such file""", RegexOption.IGNORE_CASE)
        val restricted = Regex("""embed restricted for this domain""", RegexOption.IGNORE_CASE)
        // Android's ICU regex rejects an unescaped "}": escape both braces.
        val linksObject = Regex("""links\s*=\s*(\{[^{}]*\})""")
    }
}
