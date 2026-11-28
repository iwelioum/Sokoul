package com.sokoul.sources.hosts

import com.sokoul.sources.LinkFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl

/**
 * Mail.ru video (`my.mail.ru`): the player reads a JSON "meta" document (`/+/video/meta/<id>`) that lists one signed
 * progressive file per quality (see HOSTS.md).
 */
class MailRu(private val fetcher: PageFetcher) : HostExtractor {
    override val host = "Mail.ru"

    override fun handles(url: HttpUrl): Boolean = HostUrls.isUnder(url, "my.mail.ru")

    override suspend fun extract(embedUrl: HttpUrl): HostResult = hostResult {
        val asked = mapOf("User-Agent" to BROWSER_UA, "Accept" to "text/html,application/json,*/*", "Referer" to REFERER)
        val meta = metaOf(embedUrl, asked)
        val answer = fetcher.get(meta, asked + ("Referer" to embedUrl.toString()))
        val address = bestVideo(answer.text) ?: fail(HostFailure.NotFound)
        val absolute = answer.url.resolve(address)?.toString() ?: fail(HostFailure.HostChanged)
        media(absolute, mapOf("Referer" to REFERER, "User-Agent" to BROWSER_UA), LinkFormat.File)
    }

    /** The meta document of [url]: straight from a numeric `/video/embed/<id>`, else named by the player page. */
    private suspend fun metaOf(url: HttpUrl, asked: Map<String, String>): HttpUrl {
        embedId.find(url.encodedPath)?.groupValues?.get(1)?.let { id ->
            return url.newBuilder().encodedPath("/+/video/meta/$id").query(null).fragment(null).build()
        }
        val page = fetcher.get(url, asked)
        val raw = metadataUrl.find(page.text)?.groupValues?.get(1) ?: fail(HostFailure.NotFound)
        val meta = page.url.resolve(MediaText.clean(raw)) ?: fail(HostFailure.HostChanged)
        // The page may only send us to its own host or to Mail.ru.
        if (meta.host != page.url.host && !HostUrls.isUnder(meta, "mail.ru")) fail(HostFailure.HostChanged)
        return meta
    }

    internal companion object {
        private const val REFERER = "https://my.mail.ru/"
        private val embedId = Regex("""^/video/embed/(\d+)/?$""")
        /** `"metadataUrl":"…"` on embed pages, `"metaUrl": "…"` on permalinks; the first one is the page's own video. */
        private val metadataUrl = Regex(""""(?:metadataUrl|metaUrl)"\s*:\s*"([^"]+)"""")

        /**
         * The highest-quality `videos[].url` of a meta document ("720p" before "360p"), or null when it lists none.
         * A document carrying `error` (`video_not_found`) means the video is gone.
         */
        internal fun bestVideo(json: String): String? {
            val o = Json.parseToJsonElement(json) as? JsonObject ?: fail(HostFailure.HostChanged)
            if (o["error"] != null) fail(HostFailure.Removed)
            val videos = (o["videos"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { v ->
                val url = (v["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val key = (v["key"] as? JsonPrimitive)?.content.orEmpty()
                (Regex("""\d+""").find(key)?.value?.toIntOrNull() ?: 0) to MediaText.clean(url)
            }
            return videos.maxByOrNull { it.first }?.second
        }
    }
}
