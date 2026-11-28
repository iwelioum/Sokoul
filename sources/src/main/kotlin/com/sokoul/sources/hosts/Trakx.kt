package com.sokoul.sources.hosts

import okhttp3.HttpUrl

/**
 * Trakx (`trakx.lol`) and Kokoflix (`kokoflix.lol`): French-Stream's link dispatchers, not players. Their
 * `/<family>/newPlayer.php?id=<id>` and `/<family>_go.php?id=<id>` pages answer a redirect to the real host's player
 * (DoodStream, Voe, Filemoon…), or a short text when the video is gone. Sokoul follows the redirect and hands the
 * player to the host that claims it (see HOSTS.md).
 *
 * [hosts] are the extractors a player may belong to; by default every registered host but this one.
 */
class Trakx(
    private val fetcher: PageFetcher,
    hosts: (() -> List<HostExtractor>)? = null,
) : HostExtractor {
    override val host = "Trakx"

    private val delegates: List<HostExtractor> by lazy { (hosts?.invoke() ?: Hosts.create(fetcher)).filterNot { it is Trakx } }

    override fun handles(url: HttpUrl): Boolean = isDispatcher(url)

    override suspend fun extract(embedUrl: HttpUrl): HostResult = hostResult {
        val family = familyOf(embedUrl) ?: fail(HostFailure.Unsupported)
        if (embedUrl.queryParameter("id").isNullOrBlank()) fail(HostFailure.Unsupported)
        // The dispatcher refuses clients without a browser User-Agent (403); it wants no Referer.
        val target = fetcher.landing(embedUrl, mapOf("User-Agent" to BROWSER_UA, "Accept" to "text/html,*/*"))
        // No redirect: the dispatcher answered its "No video found" / "Video unavailable" / "Connection failed" text.
        if (target == embedUrl || isDispatcher(target)) fail(HostFailure.Removed)
        val player = delegates.firstOrNull { it.handles(target) }
            // The player's host may have moved to a name its extractor does not know yet: the family says whose it is.
            ?: FAMILIES[family]?.let { name -> delegates.firstOrNull { it.host == name } }
            ?: fail(HostFailure.Unsupported)
        player.extract(target)
    }

    internal companion object {
        private val DOMAINS = listOf("trakx.lol", "kokoflix.lol")
        private val newPlayer = Regex("""^/+([A-Za-z0-9_-]{1,32})/+newplayer\.php$""", RegexOption.IGNORE_CASE)
        private val goPage = Regex("""^/+([A-Za-z0-9-]{1,32})_go\.php$""", RegexOption.IGNORE_CASE)

        /** The dispatcher's families (its path names) and the host each one sends to, as seen on 2026-11-27. */
        private val FAMILIES = buildMap<String, String> {
            listOf("voe1", "sydney", "osaka").forEach { put(it, "Voe") }
            listOf("dood", "d00d", "doood", "tod", "tokyo", "blgwar", "blgwar5").forEach { put(it, "DoodStream") }
            listOf("moon2").forEach { put(it, "Filemoon") }
        }

        fun isDispatcher(url: HttpUrl): Boolean = DOMAINS.any { HostUrls.isUnder(url, it) }

        /** The family named by a dispatcher page's path ("tokyo" for `/tokyo/newPlayer.php`, `/tokyo_go.php`), lowercase. */
        fun familyOf(url: HttpUrl): String? =
            (newPlayer.find(url.encodedPath) ?: goPage.find(url.encodedPath))?.groupValues?.get(1)?.lowercase()
    }
}
