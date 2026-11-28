package com.sokoul.sources.cpasmal

import com.sokoul.iptv.data.net.TmdbClient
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
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Cpasmal (a DLE site) read with regular HTTP requests: the search, the work page, then each listed player.
 *
 * Since 2026-11 the site gates both ends behind Cloudflare: its search answers a managed challenge (403 with
 * `cf-mitigated: challenge`) and each player button asks a Turnstile token before the site reveals the link
 * (`getxfield(this, id, field, type, event)`). Sokoul never solves either: a challenged page, or a page whose players
 * need a token, is [SourceResult.BLOCKED] at once, without asking the site again.
 */
class Cpasmal(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    site: String? = "https://www.cpasmal.rip",
) : WebSource {
    override val name = "Cpasmal"
    private val client = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    private val base: HttpUrl? = site?.trim()?.toHttpUrlOrNull()?.takeIf { allowedBase(it) }

    override suspend fun find(query: SourceQuery): SourceResult = traced {
        val base = this@Cpasmal.base ?: return@traced null
        val kind = if (query.movie) "movie" else "tv"
        val season = if (query.movie) null else query.season ?: return@traced null
        val episode = if (query.movie) null else query.episode ?: return@traced null
        val french = tmdb(kind, query.tmdbId, "fr-FR")
        val details = french ?: tmdb(kind, query.tmdbId, "en-US") ?: return@traced null
        val titles = listOfNotNull(details.title, details.originalTitle).map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { normalized(it) }
        var workPage: HttpUrl? = null
        for (title in titles) {
            val searchUrl = base.newBuilder().addQueryParameter("do", "search")
                .addQueryParameter("subaction", "search").addQueryParameter("story", title).build()
            val page = request(searchUrl, base)
            if (page.challenged) return@traced null
            val html = page.body ?: continue
            workPage = bestCard(Jsoup.parse(html, base.toString()), base, titles, details.year)
            if (workPage != null) break
        }
        val work = workPage ?: return@traced null
        val workPageAnswer = request(work, base)
        val doc = workPageAnswer.body?.let { Jsoup.parse(it, work.toString()) } ?: return@traced null
        if (season == null || episode == null) {
            players(base, doc, work)
        } else {
            val seasonUrl = doc.select("a:has(.th-seas), a[href*=saison]").firstOrNull { anchor ->
                Regex("\\b(?:season|saison)\\s*0*$season\\b", RegexOption.IGNORE_CASE).containsMatchIn(anchor.text())
            }?.let { work.resolve(it.attr("href")) }?.takeIf { it.host == base.host } ?: return@traced null
            val episodeUrl = seasonUrl.newBuilder().addPathSegment("$episode-episode.html").build()
            val episodePage = request(episodeUrl, seasonUrl).body ?: return@traced null
            players(base, Jsoup.parse(episodePage, episodeUrl.toString()), episodeUrl)
        }
    }

    /** The search card closest to one of [titles], with the year within one; null when none is close enough. */
    private fun bestCard(doc: Document, base: HttpUrl, titles: List<String>, year: Int?): HttpUrl? =
        doc.select("div.thumb").mapNotNull { card ->
            val link = card.selectFirst("a.th-capt[href], a[href]") ?: return@mapNotNull null
            val href = base.resolve(link.attr("href"))?.takeIf { it.host == base.host } ?: return@mapNotNull null
            val cardTitle = card.selectFirst(".th-capt, h2, h3, .title")?.text()?.trim()?.ifEmpty { null }
                ?: card.selectFirst("img[alt]")?.attr("alt")?.trim().orEmpty()
            // Each element's own text, spaced: Jsoup joins inline elements ("Film" + "1998" -> "Film1998").
            val cardYear = YEAR.find(card.allElements.joinToString(" ") { it.ownText() })?.value?.toIntOrNull()
            if (year != null && cardYear != null && abs(cardYear - year) > 1) return@mapNotNull null
            val score = titles.maxOfOrNull { similarity(it, cardTitle) } ?: 0.0
            if (score < 0.75) return@mapNotNull null
            href to score + if (year != null && cardYear == year) 0.15 else 0.0
        }.maxByOrNull { it.second }?.first

    /**
     * The page's players. A player button the site only opens after a Turnstile check (the current
     * `getxfield(this, id, field, type, event)`) is never asked: the page is then noted as blocked.
     */
    private suspend fun players(base: HttpUrl, doc: Document, page: HttpUrl): List<SourceLink> {
        val buttons = doc.select(".liens-c .lien[onclick]").map { it.attr("onclick") }
        val legacy = buttons.mapNotNull { LEGACY_CALL.find(it)?.destructured }
            .map { (id, field, token) -> Triple(id, field, token) }.distinct()
        if (legacy.isEmpty()) {
            val gated = buttons.any { GATED_CALL.containsMatchIn(it) } ||
                doc.select("script[src*=challenges.cloudflare.com/turnstile]").isNotEmpty()
            if (gated) siteTrace()?.note(SourceResult.BLOCKED)
            return emptyList()
        }
        return legacy.filterNot { (_, field, _) -> field.contains("trailer", true) }.mapNotNull { (id, field, token) ->
            val endpoint = base.newBuilder().addPathSegments("engine/ajax/getxfield.php")
                .addQueryParameter("id", id).addQueryParameter("xfield", field).addQueryParameter("token", token).build()
            val answer = request(endpoint, page)
            if (answer.challenged) return emptyList()
            val source = SRC.find(answer.body ?: return@mapNotNull null)?.groupValues?.get(1) ?: return@mapNotNull null
            val url = page.resolve(source.trim())?.takeIf { it.scheme == "https" && it.host != base.host } ?: return@mapNotNull null
            val label = when {
                field.contains("vostfr", true) -> "VOSTFR"
                field.contains("_vf", true) -> "VF"
                else -> ""
            }
            SourceLink(name, field.substringBefore('_').ifBlank { url.host }, url.toString(), audioLanguageOf(label), format = LinkFormat.Embed)
        }
    }

    /** One answer: its body when it succeeded, and whether Cloudflare answered with a challenge instead of the site. */
    private class Page(val body: String?, val challenged: Boolean)

    private suspend fun request(url: HttpUrl, referer: HttpUrl): Page = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Referer", referer.toString())
                .header("Accept", "text/html,*/*").build())
                .execute().use { response ->
                    siteTrace()?.answer(url, response)
                    val body = response.body?.string()
                    val challenged = isChallenge(response, body)
                    if (challenged) siteTrace()?.note(SourceResult.BLOCKED)
                    Page(body?.takeIf { response.isSuccessful && !challenged }, challenged)
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            siteTrace()?.error(error)
            Page(null, false)
        }
    }

    private fun normalized(value: String) = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun similarity(a: String, b: String): Double {
        val left = normalized(a)
        val right = normalized(b)
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val previous = IntArray(right.length + 1) { it }
        val current = IntArray(right.length + 1)
        for (i in left.indices) {
            current[0] = i + 1
            for (j in right.indices) current[j + 1] =
                minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + if (left[i] == right[j]) 0 else 1)
            current.copyInto(previous)
        }
        return 1.0 - previous[right.length].toDouble() / maxOf(left.length, right.length)
    }

    internal companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"
        val YEAR = Regex("\\b(?:19|20)\\d{2}\\b")
        val SRC = Regex("""(?i)src\s*=\s*["']([^"']+)""")
        /** The former open player call: `getxfield('id', 'field', 'token')`. */
        val LEGACY_CALL = Regex("""getxfield\(\s*['"]([^'"]+)['"]\s*,\s*['"]([^'"]+)['"]\s*,\s*['"]([^'"]+)['"]\s*\)""")
        /** The current call, whose link the site only gives after a Turnstile check. */
        val GATED_CALL = Regex("""getxfield\(\s*this\s*,""")

        /** Cloudflare's challenge, answered instead of the page (its header, or its page on a 403/503). */
        fun isChallenge(response: Response, body: String?): Boolean =
            response.header("cf-mitigated").equals("challenge", ignoreCase = true) ||
                (response.code in setOf(403, 503) && body != null &&
                    (body.contains("<title>Just a moment", ignoreCase = true) || body.contains("/cdn-cgi/challenge-platform/")))

        /** An https site address; plain http only for a loopback test server. */
        fun allowedBase(url: HttpUrl): Boolean =
            url.scheme == "https" || (url.scheme == "http" && url.host in setOf("localhost", "127.0.0.1", "[::1]", "::1"))
    }
}
