package com.sokoul.pc.dev

import com.sokoul.desktop.data.Catalog
import com.sokoul.desktop.data.DesktopDb
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import com.sokoul.sources.hosts.HostResult
import com.sokoul.sources.hosts.Hosts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Live check of the server's streaming sites (`sources/`, as `DefaultSources` builds them) against real titles: for
 * each site and title, what the search answered, and whether the first links really play — an embed through Sokoul's
 * own host extractor, a media link by reading its first bytes. Prints site, host and outcome names only, never a link
 * or a key.
 *
 * Arguments (optional): `kind:tmdbId[:season:episode]:Label`…; `-Psites=Wiflix,KissKH` limits the sites.
 */
fun main(args: Array<String>): Unit = runBlocking {
    val catalog = Catalog(DesktopDb.open())
    val key = catalog.key()
    if (key.isBlank()) {
        println("no TMDB key in the local database")
        exitProcess(1)
    }
    val tmdb: suspend (String, Int, String) -> com.sokoul.iptv.data.net.TmdbClient.NamesAndImages? =
        { k, id, l -> catalog.tmdb.namesAndImages(key, k, id, l) }
    val http = catalog.http
    val blocked = com.sokoul.sources.catalogueDns(http)
    val all = listOf<WebSource>(
        com.sokoul.sources.purstream.PurStream(http, tmdb = { k, id -> tmdb(k, id, "fr-FR") }),
        com.sokoul.sources.coflix.Coflix(http, tmdb = tmdb, dns = blocked),
        com.sokoul.sources.fstream.FStream(http, tmdb = tmdb, dns = blocked),
        com.sokoul.sources.wiflix.Wiflix(http, tmdb = tmdb),
        com.sokoul.sources.swiftflow.SwiftFlow(http, System.getenv("SOKOUL_SWIFTFLOW_BASE_URL"), System.getenv("SOKOUL_SWIFTFLOW_API_KEY")),
        com.sokoul.sources.omega.Omega(http, { k, id -> catalog.tmdb.imdbId(key, k, id) }),
        com.sokoul.sources.cpasmal.Cpasmal(http, tmdb = tmdb),
        com.sokoul.sources.j1f.J1F(http, tmdb = tmdb, site = System.getenv("SOKOUL_J1F_BASE_URL") ?: com.sokoul.sources.j1f.J1F.DEFAULT_SITE),
        com.sokoul.sources.voirdrama.VoirDrama(http, tmdb = tmdb),
        com.sokoul.sources.kisskh.KissKH(http, tmdb = tmdb, dns = blocked),
    )
    val only = System.getProperty("sokoul.sites")?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }.orEmpty()
    val sites = if (only.isEmpty()) all else all.filter { it.name.lowercase() in only }
    val queries = args.mapNotNull(::parse).ifEmpty {
        listOf(
            SourceQuery("movie", 27205) to "Inception",
            SourceQuery("movie", 693134) to "Dune2",
            SourceQuery("movie", 77338) to "Intouchables",
            SourceQuery("movie", 1022789) to "ViceVersa2",
            SourceQuery("movie", 496243) to "Parasite",
            SourceQuery("tv", 1396, 1, 1) to "BreakingBad",
            SourceQuery("tv", 93405, 1, 1) to "SquidGame",
            SourceQuery("tv", 94605, 1, 1) to "Arcane",
        )
    }
    val probe = http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()

    suspend fun plays(link: SourceLink): String = withContext(Dispatchers.IO) {
        var url = link.url
        var hls = link.format == LinkFormat.Hls
        var headers = link.headers
        when (link.format) {
            LinkFormat.Frame -> return@withContext "frame"
            LinkFormat.Embed -> {
                val host = Hosts.forUrl(url) ?: return@withContext "no-extractor"
                val result = withTimeoutOrNull(30_000) { runCatching { host.extract(Hosts.embedUrl(url)!!) }.getOrNull() }
                    ?: return@withContext "extract-timeout"
                when (result) {
                    is HostResult.Failed -> return@withContext "extract-" + result.reason.name
                    is HostResult.Media -> {
                        url = result.url
                        hls = result.format == LinkFormat.Hls
                        headers = headers + result.headers
                    }
                }
            }
            else -> Unit
        }
        val request = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
            if (!hls) header("Range", "bytes=0-2047")
        }.build()
        runCatching {
            probe.newCall(request).execute().use { r ->
                val head = r.body?.byteStream()?.readNBytes(2048)?.toString(Charsets.ISO_8859_1).orEmpty()
                when {
                    !r.isSuccessful -> "http-${r.code}"
                    hls && !head.trimStart().startsWith("#EXTM3U") -> "not-a-playlist"
                    !hls && head.contains("<html", true) -> "html-not-media"
                    else -> "PLAYS"
                }
            }
        }.getOrElse { it.javaClass.simpleName }
    }

    for ((query, label) in queries) {
        println("\n=== $label (${query.kind} ${query.tmdbId}${query.season?.let { " S${it}E${query.episode}" } ?: ""})")
        coroutineScope {
            sites.map { site ->
                async {
                    val t0 = System.currentTimeMillis()
                    val result = withTimeoutOrNull(45_000) { runCatching { site.find(query) }.getOrElse { SourceResult.Unavailable("crash:" + it.javaClass.simpleName) } }
                        ?: SourceResult.Unavailable("timeout")
                    val took = System.currentTimeMillis() - t0
                    val line = when (result) {
                        is SourceResult.Found -> {
                            val links = result.links
                            val outcomes = links.take(20).map { link -> hostName(link) to plays(link) }
                            val playing = outcomes.count { it.second == "PLAYS" || it.second == "frame" }
                            val checked = listOf("plays $playing/${outcomes.size}") +
                                outcomes.filter { it.second != "PLAYS" }.map { (host, why) -> "$host=$why" }
                            val hosts = links.groupingBy { "${hostName(it)}${if (it.format == LinkFormat.Embed && Hosts.forUrl(it.url) == null) "(none)" else ""}" }.eachCount()
                            "FOUND ${links.size} [${links.groupingBy { it.format.name }.eachCount()}] lang=${links.groupingBy { it.language?.name ?: "?" }.eachCount()} hosts=$hosts | ${checked.joinToString(" ")}"
                        }
                        SourceResult.NotFound -> "NOT_FOUND"
                        is SourceResult.Unavailable -> "UNAVAILABLE ${result.reason}"
                    }
                    "SITE|${site.name}|$label|${took}ms|$line"
                }
            }.awaitAll().forEach(::println)
        }
    }
    exitProcess(0)
}

private fun hostName(link: SourceLink): String =
    runCatching { java.net.URI(link.url).host.removePrefix("www.") }.getOrNull() ?: "?"

private fun parse(arg: String): Pair<SourceQuery, String>? {
    val p = arg.split(':')
    val id = p.getOrNull(1)?.toIntOrNull() ?: return null
    return if (p[0] == "tv") SourceQuery("tv", id, p.getOrNull(2)?.toIntOrNull() ?: 1, p.getOrNull(3)?.toIntOrNull() ?: 1) to p.getOrElse(4) { "tv$id" }
    else SourceQuery("movie", id) to p.getOrElse(2) { "movie$id" }
}
