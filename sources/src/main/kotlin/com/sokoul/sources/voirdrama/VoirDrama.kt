package com.sokoul.sources.voirdrama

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
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** VoirDrama's pages read the way the Sokoul server reads them (`API/Mainapi/routes/voirdrama.js`). */
internal object VoirDramaSite {
    private val MONTHS = mapOf("Jan" to "01", "Feb" to "02", "Mar" to "03", "Apr" to "04", "May" to "05", "Jun" to "06",
        "Jul" to "07", "Aug" to "08", "Sep" to "09", "Oct" to "10", "Nov" to "11", "Dec" to "12")

    /** "Jan 20, 2008" → "2008-01-20", the site's release date as TMDB writes it. */
    fun date(text: String): String? {
        val parts = text.trim().split(Regex("[\\s,]+"))
        if (parts.size < 3) return null
        val month = MONTHS[parts[0].take(3)] ?: return null
        return "${parts[2]}-$month-${parts[1].padStart(2, '0')}"
    }

    /** Whether two `yyyy-mm-dd` dates are at most [days] apart (a broadcaster's and a streamer's premiere can differ). */
    fun near(a: String, b: String, days: Long = 3): Boolean {
        val x = runCatching { LocalDate.parse(a) }.getOrNull() ?: return false
        val y = runCatching { LocalDate.parse(b) }.getOrNull() ?: return false
        return abs(ChronoUnit.DAYS.between(x, y)) <= days
    }

    /** Every date a drama page shows (start and end of broadcast), as `yyyy-mm-dd`. */
    fun pageDates(html: String): List<String> = Jsoup.parse(html).select(".summary-content").mapNotNull { date(it.text()) }

    /**
     * The VOSTFR page of [episode] among a drama page's episode links. Their slug is not always the page's own
     * (`/drama/imawa-no-kuni-no-alice/alice-in-borderland-01-vostfr/`), so the number is read from the link's end.
     */
    fun episodeLink(html: String, page: String, episode: Int): String? {
        val base = page.trimEnd('/') + "/"
        return Jsoup.parse(html).select("a[href]").map { it.attr("href").trim() }.firstOrNull { href ->
            href.startsWith(base) && episodeEnd.find(href.removePrefix(base))?.groupValues?.get(1)?.toIntOrNull() == episode
        }
    }

    private val episodeEnd = Regex("""^[a-z0-9-]*?-(\d{1,4})-vostfr/?$""", RegexOption.IGNORE_CASE)

    /** A title the site's search can find: Latin script (it finds nothing for "눈물의 여왕"). */
    fun searchable(title: String?): Boolean =
        !title.isNullOrBlank() && title.any { it.isLetterOrDigit() } && title.all { !it.isLetter() || it.code < 0x250 }

    /** The reader's name the apps show: the site's label, made exact where it is ambiguous ("RU" is Ok.ru or Mail.ru). */
    fun playerName(label: String, url: String): String = when (label) {
        "RU" -> if (hostOf(url)?.let { it == "mail.ru" || it.endsWith(".mail.ru") } == true) "Mail.ru" else "Ok.ru"
        else -> mapOf("VIDM" to "Vidmoly", "VOE" to "Voe", "UQLOAD" to "Uqload", "UPSTREAM" to "Upstream", "DOOD" to "Doodstream")
            .getOrDefault(label, label)
    }

    /** The search answer's results (between its ASP markers): page link and the date shown beside it. */
    fun results(raw: String): List<Pair<String, String?>> {
        val html = Regex("___ASPSTART_HTML___([\\s\\S]*?)___ASPEND_HTML___").find(raw)?.groupValues?.get(1) ?: return emptyList()
        val doc = Jsoup.parse(html)
        val items = doc.select("div.item").mapNotNull { item ->
            item.selectFirst("a.asp_res_url")?.attr("href")?.takeIf { it.isNotEmpty() }?.let { it to item.selectFirst(".summary-content")?.text() }
        }
        return items.ifEmpty { doc.select("div.asp_content h3 a.asp_res_url").map { it.attr("href") to null }.take(1) }
    }

    /** The episode page's players (`var thisChapterSources = {name: "<iframe src=…>"}`). */
    fun sources(html: String): List<Pair<String, String>> {
        val raw = Regex("var thisChapterSources = (\\{[\\s\\S]*?\\});").find(html)?.groupValues?.get(1) ?: return emptyList()
        val o = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        return o.mapNotNull { (key, value) ->
            val text = (value as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val url = Regex("<iframe[^>]+src=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
                ?: Regex("https?://[^\"\\s']+").find(text)?.value?.takeIf { "google.com/recaptcha" !in it && "admin-ajax.php" !in it }
                ?: return@mapNotNull null
            val name = key.replace("☰", "").replace(Regex("LECTEUR\\s*\\d+", RegexOption.IGNORE_CASE), "").trim()
            playerName(name, url) to url
        }
    }
}

/** VoirDrama (series only, VOSTFR): the season's page found by its first air date, then the episode's players. */
class VoirDrama(
    http: OkHttpClient,
    private val tmdb: suspend (kind: String, id: Int, language: String) -> TmdbClient.NamesAndImages?,
    private val site: String = "https://voirdrama.to",
    private val now: () -> Long = System::currentTimeMillis,
) : WebSource {
    override val name = "VoirDrama"
    private val client = http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val pages = ConcurrentHashMap<String, Pair<Long, String>>()

    override suspend fun find(query: SourceQuery): SourceResult = traced { links(query) }

    private suspend fun links(query: SourceQuery): List<SourceLink>? {
        if (query.movie) return null
        val season = query.season ?: return null
        val episode = query.episode ?: return null
        val page = page(query.tmdbId, season) ?: return null
        val clean = page.trimEnd('/')
        val slug = clean.substringAfterLast('/')
        // The usual address first; when the episode is named otherwise, the drama page's own link to it.
        val html = get("$clean/$slug-${episode.toString().padStart(2, '0')}-vostfr/")
            ?: get(page)?.let { VoirDramaSite.episodeLink(it, page, episode) }?.let { get(it) }
            ?: return null
        return VoirDramaSite.sources(html).mapNotNull { (player, raw) ->
            val url = raw.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            SourceLink(name, player.ifBlank { null } ?: hostOf(url) ?: name, url, audioLanguageOf("VOSTFR"), format = LinkFormat.Embed)
        }
    }

    private suspend fun page(tmdbId: Int, season: Int): String? {
        val key = "$tmdbId:$season"
        pages[key]?.takeIf { it.first > now() }?.let { return it.second.ifEmpty { null } }
        val work = tmdb("tv", tmdbId, "fr-FR") ?: return null
        // The French title first, then the original one when the site's search can read it (romanised, English).
        val names = listOfNotNull(work.title, work.originalTitle).filter(VoirDramaSite::searchable).map { it.trim() }.distinct()
        if (names.isEmpty()) return null
        // A later season without its own date must not land on the first season's page.
        val airDate = work.seasonDates[season] ?: work.firstAirDate?.takeIf { season == 1 }
        // "Squid Game 2" is the site's name for season 2; the plain title lists every season too.
        val queries = names.flatMap { if (season > 1) listOf("$it $season", it) else listOf(it) }.distinct()
        val checked = HashSet<String>()
        var budget = PAGE_CHECKS
        var near: String? = null
        var chosen: String? = null
        for (query in queries) {
            val results = search(query)?.let(VoirDramaSite::results).orEmpty().filter { checked.add(it.first) }
            if (results.isEmpty()) continue
            if (airDate == null) {
                chosen = results.first().first
                break
            }
            chosen = results.firstOrNull { it.second?.let(VoirDramaSite::date) == airDate }?.first
            if (chosen != null) break
            // The date is not always beside the result: the page itself carries it (start and end of broadcast).
            for ((link, _) in results) {
                if (budget <= 0) break
                budget--
                val dates = get(link)?.let(VoirDramaSite::pageDates) ?: continue
                if (airDate in dates) {
                    chosen = link
                    break
                }
                if (near == null && dates.any { VoirDramaSite.near(it, airDate) }) near = link
            }
            if (chosen != null) break
        }
        chosen = chosen ?: near
        // "Not on the site" is remembered for an hour, but not when the site could not be read.
        if (chosen != null || siteTrace()?.failure == null) pages[key] = (now() + if (chosen == null) HOUR_MS else DAY_MS) to chosen.orEmpty()
        return chosen
    }

    private suspend fun search(query: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val body = FormBody.Builder().add("action", "ajaxsearchpro_search").add("aspp", query).add("asid", "7").add("asp_inst_id", "7_1")
                .add("options", "aspf[vf__1]=vf&asp_gen[]=excerpt&asp_gen[]=content&asp_gen[]=title&filters_initial=1&filters_changed=0&qtranslate_lang=0&current_page_id=510").build()
            val u = "$site/wp-admin/admin-ajax.php".toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(Request.Builder().url(u).header("User-Agent", USER_AGENT).header("Referer", "$site/").post(body).build())
                    .execute().use { r -> trace?.answer(u, r); if (r.isSuccessful) r.body?.string() else null }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private suspend fun get(url: String): String? {
        val trace = siteTrace()
        return withContext(Dispatchers.IO) {
            val u = url.toHttpUrlOrNull() ?: return@withContext null
            try {
                client.newCall(Request.Builder().url(u).header("User-Agent", USER_AGENT).header("Referer", "$site/").build()).execute()
                    .use { r -> trace?.answer(u, r); if (r.isSuccessful) r.body?.string() else null }
            } catch (c: CancellationException) { throw c } catch (e: Exception) { trace?.error(e); null }
        }
    }

    private companion object {
        const val HOUR_MS = 60 * 60_000L
        const val DAY_MS = 24 * HOUR_MS
        /** Drama pages read, at most, to find the one whose date is the season's. */
        const val PAGE_CHECKS = 6
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
