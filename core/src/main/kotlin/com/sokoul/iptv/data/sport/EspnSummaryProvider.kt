package com.sokoul.iptv.data.sport

import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.net.await
import okhttp3.OkHttpClient
import okhttp3.Request

/** ESPN's public match summary: no key, no account. Throws when ESPN cannot be asked, so the engine counts it. */
class EspnSummaryProvider(private val http: OkHttpClient, private val clock: () -> Long = System::currentTimeMillis) : SportDetailProvider {
    override val name = EspnSummaryParser.PROVIDER

    override suspend fun detail(league: SportLeague, eventId: String): MatchDetail? {
        require(eventId.all { it.isDigit() }) { "ESPN ids are numeric" }
        val url = "https://site.api.espn.com/apis/site/v2/sports/${league.path}/summary?event=$eventId&region=fr&lang=fr"
        http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).await().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw java.io.IOException("ESPN answered ${r.code}")
            return EspnSummaryParser.parse(r.body.string(), league, clock())
        }
    }
}
