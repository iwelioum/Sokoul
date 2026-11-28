package com.sokoul.sources.swiftflow

import com.sokoul.sources.LinkFormat
import com.sokoul.sources.MediaUrls
import com.sokoul.sources.SourceLink
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.hostOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup

/**
 * SwiftFlow's answers read without the network. The player route carries the partner key in its address, so no link
 * handed on may contain it: the links are the media files the API lists, or what its player page plays.
 */
internal object SwiftFlowSite {
    /** A film's media entries (`data.sources[]` with a `url`), in the API's order. */
    fun movieEntries(data: JsonObject): List<JsonObject> =
        (data["sources"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** One episode's entries in `data.seasons[]` ("S01" or 1) × `episodes[].episode_number`. */
    fun episodeEntries(data: JsonObject, season: Int, episode: Int): List<JsonObject> {
        val seasonObj = (data["seasons"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { text(it["season"])?.replace(Regex("\\D"), "")?.toIntOrNull() == season } ?: return emptyList()
        return (seasonObj["episodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { text(it["episode_number"])?.toDoubleOrNull() == episode.toDouble() }
    }

    /** The playable files among [entries], each labelled by its quality and size, never one that holds [key]. */
    fun links(source: String, entries: List<JsonObject>, key: String): List<SourceLink> = entries.mapNotNull { e ->
        val url = text(e["url"])?.trim()?.takeIf { safe(it, key) && MediaUrls.parse(it) != null } ?: return@mapNotNull null
        val format = text(e["format"]) ?: text(e["type"])
        val linkFormat = when {
            MediaUrls.hls(url, format) -> LinkFormat.Hls
            MediaUrls.file(url, format) -> LinkFormat.File
            else -> LinkFormat.Embed
        }
        SourceLink(source, label(e).ifEmpty { source }, url, language(e), quality(e), linkFormat)
    }

    /** The entry's audio as the API writes it ("VF", "VOSTFR"); VF when it says nothing, the server's rule. */
    fun language(e: JsonObject) = audioLanguageOf(text(e["language"]) ?: "VF")

    fun quality(e: JsonObject): String? = text(e["quality"])?.takeIf { it.isNotBlank() && !it.equals("Unknown", true) }

    /** "1080p · 2.1 GB", as the server labels an entry. */
    fun label(e: JsonObject): String = listOfNotNull(quality(e), text(e["size"])?.takeIf { it.isNotBlank() }).joinToString(" · ")

    /**
     * What the player page plays: a `<video>`/`<source>`, a `file:`/`src:` media address in its scripts, or the host
     * player it frames. Nothing that points back at the API (and so carries the key).
     */
    fun fromPlayerPage(source: String, html: String, pageUrl: String, key: String, language: String?, quality: String?): List<SourceLink> {
        val doc = Jsoup.parse(html, pageUrl)
        val apiHost = hostOf(pageUrl)
        val found = LinkedHashMap<String, LinkFormat>()
        fun keep(raw: String?, embed: Boolean) {
            val url = raw?.trim()?.replace("\\/", "/")?.let { if (it.startsWith("//")) "https:$it" else it } ?: return
            if (!safe(url, key) || MediaUrls.parse(url) == null) return
            if (embed && hostOf(url) == apiHost) return
            found.putIfAbsent(url, when {
                MediaUrls.hls(url, null) -> LinkFormat.Hls
                MediaUrls.file(url) -> LinkFormat.File
                else -> LinkFormat.Embed
            })
        }
        doc.select("video[src], video source[src], source[src]").forEach { keep(it.absUrl("src"), false) }
        val scripts = doc.select("script").joinToString("\n") { it.data() }.replace("\\/", "/")
        Regex("""["'](https?:)?//[^"'\s]+?\.(?:m3u8|mp4)(?:\?[^"'\s]*)?["']""").findAll(scripts)
            .forEach { keep(it.value.trim('"', '\''), false) }
        doc.select("iframe[src]").forEach { keep(it.absUrl("src"), true) }
        val lang = audioLanguageOf(language ?: "VF")
        return found.map { (url, format) ->
            SourceLink(source, if (format == LinkFormat.Embed) hostOf(url) ?: source else source, url, lang, quality, format)
        }
    }

    /** An address that may leave this source: no partner key in it, in clear or as the query parameter. */
    fun safe(url: String, key: String): Boolean =
        (key.isBlank() || key !in url) && !Regex("[?&]api_key=", RegexOption.IGNORE_CASE).containsMatchIn(url)

    private fun text(e: Any?): String? = (e as? JsonPrimitive)?.contentOrNull
}
