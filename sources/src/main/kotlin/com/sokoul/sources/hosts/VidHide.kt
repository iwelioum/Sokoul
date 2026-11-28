package com.sokoul.sources.hosts

import com.sokoul.sources.LinkFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl

/**
 * VidHide (EarnVids) and its many names (`minochinos.com`, `dingtezuni.com`, `vidhideplus.com`… all redirecting to the
 * current one, `callistanise.com` on 2026-11-27): a packed jwplayer setup at `<origin>/v/<id>` whose `links` object
 * holds the HLS masters (see HOSTS.md).
 */
class VidHide(private val fetcher: PageFetcher) : HostExtractor {
    override val host = "VidHide"

    override fun handles(url: HttpUrl): Boolean = HostUrls.nameOf(url) in NAMES

    override suspend fun extract(embedUrl: HttpUrl): HostResult = hostResult {
        val id = embedUrl.pathSegments.lastOrNull { it.isNotEmpty() }?.removeSuffix(".html")?.removePrefix("embed-")
            ?.takeIf { fileCode.matches(it) } ?: fail(HostFailure.Unsupported)
        val origin = HostUrls.originOf(embedUrl)
        val asked = mapOf("User-Agent" to BROWSER_UA, "Accept" to "text/html,*/*", "Referer" to "$origin/")
        val page = fetcher.get(embedUrl.newBuilder().encodedPath("/v/$id").query(null).fragment(null).build(), asked)
        if (gone.containsMatchIn(page.text)) fail(HostFailure.Removed)
        // The uploader allows only some sites to embed the video, whatever the Referer: nothing to read.
        if (restricted.containsMatchIn(page.text)) fail(HostFailure.Blocked)
        val texts = PackedScript.unpackAll(page.text) + page.text
        val address = texts.firstNotNullOfOrNull { masterIn(it, page.url) } ?: fail(HostFailure.NotFound)
        val site = HostUrls.originOf(page.url)
        val playback = mapOf("Referer" to "$site/", "Origin" to site, "User-Agent" to BROWSER_UA)
        media(address, playback, LinkFormat.Hls, subtitlesIn(texts, page.url))
    }

    /** The master of the `links` object (plain-TS `hls2` first, then `hls4`, then `hls3`), else a written `.m3u8`. */
    private fun masterIn(text: String, page: HttpUrl): String? {
        val links = linksObject.find(text)?.groupValues?.get(1)?.let { raw ->
            runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        }
        val listed = PREFERRED.mapNotNull { key -> (links?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content }
        val written = listOfNotNull(MediaText.firstSourceFile(text)) + MediaText.quotedPlaylists(text)
        return (listed + written).asSequence()
            .map(MediaText::clean)
            .mapNotNull { raw -> if (raw.startsWith("//")) null else page.resolve(raw)?.takeIf { it.scheme == "https" || it.host == page.host } }
            .firstOrNull()?.toString()
    }

    /** The jwplayer caption tracks (`.vtt`/`.srt`), with their language read from the label or the file name. */
    internal fun subtitlesIn(texts: List<String>, page: HttpUrl): List<HostSubtitle> {
        val found = LinkedHashMap<String, HostSubtitle>()
        for (text in texts) {
            for (block in tracksBlock.findAll(text.replace("\\/", "/"))) {
                for (entry in trackEntry.findAll(block.groupValues[1])) {
                    val fields = entry.value
                    val kind = MediaText.stringField(fields, "kind")?.lowercase() ?: "captions"
                    if (kind != "captions" && kind != "subtitles") continue
                    val url = MediaText.stringField(fields, "file")?.let { page.resolve(it) } ?: continue
                    val name = url.pathSegments.lastOrNull().orEmpty()
                    if (!subtitleFile.matches(name)) continue
                    val label = MediaText.stringField(fields, "label").orEmpty()
                    val language = languageOf("$label ${name.replace(Regex("[_.-]"), " ")}")
                    found.getOrPut(url.toString()) {
                        HostSubtitle(url.toString(), label.ifBlank { language?.uppercase() ?: "Track ${found.size + 1}" }, language)
                    }
                    if (found.size >= 20) return found.values.toList()
                }
            }
        }
        return found.values.toList()
    }

    private companion object {
        /** The names seen redirecting to the current VidHide domain (and VidHide's own older ones). */
        val NAMES = setOf(
            "callistanise", "minochinos", "dingtezuni", "vidhide", "vidhideplus", "vidhidepro", "vidhidefast", "filelions",
        )
        val PREFERRED = listOf("hls2", "hls4", "hls3")
        val fileCode = Regex("[0-9A-Za-z]{6,32}")
        val gone = Regex("""no longer available|has been deleted|File Not Found""", RegexOption.IGNORE_CASE)
        val restricted = Regex("""embed restricted for this domain""", RegexOption.IGNORE_CASE)
        // Android's ICU regex rejects an unescaped "}": escape both braces.
        val linksObject = Regex("""links\s*=\s*(\{[^{}]*\})""")
        val tracksBlock = Regex("""tracks\s*:\s*\[([\s\S]{0,8000}?)\]""")
        val trackEntry = Regex("""\{[^{}]*\}""")
        val subtitleFile = Regex(""".+\.(vtt|srt)""", RegexOption.IGNORE_CASE)
        val languages = listOf(
            "fr" to Regex("""\b(fr|fra|fre|french|fran[cç]ais)\b""", RegexOption.IGNORE_CASE),
            "en" to Regex("""\b(en|eng|english|anglais)\b""", RegexOption.IGNORE_CASE),
            "es" to Regex("""\b(es|spa|spanish|espa[nñ]ol)\b""", RegexOption.IGNORE_CASE),
            "de" to Regex("""\b(de|ger|deu|german|deutsch)\b""", RegexOption.IGNORE_CASE),
            "it" to Regex("""\b(it|ita|italian|italiano)\b""", RegexOption.IGNORE_CASE),
            "pt" to Regex("""\b(pt|por|portuguese|portugu[eê]s)\b""", RegexOption.IGNORE_CASE),
            "ar" to Regex("""\b(ar|ara|arabic|arabe)\b""", RegexOption.IGNORE_CASE),
        )

        fun languageOf(text: String): String? = languages.firstOrNull { it.second.containsMatchIn(text) }?.first
    }
}
