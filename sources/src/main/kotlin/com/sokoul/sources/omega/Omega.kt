package com.sokoul.sources.omega

import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.audioLanguageOf
import com.sokoul.sources.siteTrace
import com.sokoul.sources.traced
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/**
 * FrenchCloud lookup by the title's IMDb identity, matching the former Omega catalog path (`/film/<n>`,
 * `/serial/<n>`).
 *
 * The catalogue's last address, `https://frenchcloud.cam`, expired at its registrar in 2026 (its name servers no
 * longer answer and the address shows a parking page), and no successor is known. The source is therefore off unless
 * a [site] is given: with none, or with one that is not an https address, every search is [SourceResult.NotFound]
 * without a request, so a dead catalogue never costs a search its DNS timeout.
 */
class Omega(
    http: OkHttpClient,
    private val imdbId: suspend (kind: String, id: Int) -> String?,
    site: String? = null,
) : WebSource {
    override val name = "Omega"
    private val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
    private val base: HttpUrl? = site?.trim()?.toHttpUrlOrNull()?.takeIf { allowedBase(it) }

    override suspend fun find(query: SourceQuery): SourceResult = traced {
        val base = this@Omega.base ?: return@traced null
        val kind = if (query.movie) "movie" else "tv"
        val season = if (query.movie) null else query.season ?: return@traced null
        val episode = if (query.movie) null else query.episode ?: return@traced null
        val identity = imdbId(kind, query.tmdbId)?.trim()?.takeIf { IMDB.matches(it) } ?: return@traced null
        val number = identity.removePrefix("tt")
        val path = if (query.movie) "film/$number" else "serial/$number"
        val page = request(base, base.newBuilder().addPathSegments(path).build()) ?: return@traced null
        val links = try {
            if (season == null || episode == null) moviePlayers(base, page) else episodePlayers(base, page, season, episode)
        } catch (odd: RuntimeException) {
            null
        }
        // An answer without the catalogue's player or episode list is not FrenchCloud's page (a parking page, a new owner).
        if (links == null) siteTrace()?.note(SourceResult.HOST_CHANGED)
        links
    }

    /** The film page's mirrors; null when the page is not a FrenchCloud film page. */
    private fun moviePlayers(base: HttpUrl, html: String): List<SourceLink>? {
        val doc = Jsoup.parse(html)
        if (doc.select("._player").isEmpty()) return null
        return doc.select("._source_list li[data-link], ._player-mirrors li[data-link]")
            .mapNotNull { element ->
                val url = playerUrl(base, element.attr("data-link")) ?: return@mapNotNull null
                SourceLink(name, element.text().trim().ifBlank { url.host }, url.toString(), null,
                    "HD".takeIf { element.hasClass("fullhd") }, LinkFormat.Embed)
            }.distinctBy { it.url }
    }

    /** The requested episode's players; null when the page is not a FrenchCloud series page. */
    private fun episodePlayers(base: HttpUrl, html: String, season: Int, episode: Int): List<SourceLink>? {
        val doc = Jsoup.parse(html)
        if (doc.select("._root").isEmpty()) return null
        val seasonNumbers = doc.select("._stab[data-season]").mapNotNull { tab ->
            val number = Regex("\\d+").find(tab.text())?.value?.toIntOrNull() ?: return@mapNotNull null
            tab.attr("data-season") to number
        }.toMap()
        return doc.select("._grp[data-season]").flatMap { group ->
            val groupSeason = seasonNumbers[group.attr("data-season")]
                ?: SEASON.find(group.selectFirst("._ep[data-label]")?.attr("data-label").orEmpty())
                    ?.groupValues?.get(1)?.toIntOrNull()
            if (groupSeason != season) return@flatMap emptyList()
            group.select("._ep[data-link]").mapNotNull { entry ->
                val label = entry.attr("data-label") + " " + entry.selectFirst("._ept")?.text().orEmpty()
                val episodeNumber = EPISODE.find(label)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("\\d+").find(entry.selectFirst("._epn")?.text().orEmpty())?.value?.toIntOrNull()
                if (episodeNumber != episode) return@mapNotNull null
                val url = playerUrl(base, entry.attr("data-link")) ?: return@mapNotNull null
                val language = if (Regex("vostfr", RegexOption.IGNORE_CASE).containsMatchIn(label)) "VOSTFR" else "VF"
                SourceLink(name, url.host, url.toString(), audioLanguageOf(language), format = LinkFormat.Embed)
            }
        }.distinctBy { it.url }
    }

    /** A player on another site, over https; the catalogue's own pages and anything else are left out. */
    private fun playerUrl(base: HttpUrl, raw: String): HttpUrl? =
        raw.trim().takeIf { it.isNotEmpty() }?.let(base::resolve)?.takeIf { it.scheme == "https" && it.host != base.host }

    private suspend fun request(base: HttpUrl, url: HttpUrl): String? = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Referer", base.toString()).build())
                .execute().use { response ->
                    siteTrace()?.answer(url, response)
                    if (response.isSuccessful) response.body?.string() else null
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            siteTrace()?.error(error)
            null
        }
    }

    internal companion object {
        val IMDB = Regex("tt\\d{5,12}")
        val SEASON = Regex("\\bS(\\d+)\\b", RegexOption.IGNORE_CASE)
        val EPISODE = Regex("\\bE(\\d+)\\b", RegexOption.IGNORE_CASE)
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"

        /** An https catalogue address; plain http only for a loopback test server. */
        fun allowedBase(url: HttpUrl): Boolean =
            url.scheme == "https" || (url.scheme == "http" && url.host in setOf("localhost", "127.0.0.1", "[::1]", "::1"))
    }
}
