package com.sokoul.sources.kisskh

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KissKHTest {
    @Test fun the_kkey_is_the_one_the_server_computes() {
        // Reference values from API/Mainapi/services/kisskh/kkey.js with the approved algorithm (node, 2026-11-28).
        assertEquals(
            "23DC3EEF3D9B5DF88849AF476B008D4A58F9F3ACAB38A549C34AB3E473B7B3328BF080D795B810DF74E2DD76B6998B74CFA8BA86F6D6475708E88A44B762E3C576A1990EFFE4FF40291730B851812E47A89F38E89D57750449910D068F584D8C62EF5E91C838C93469EC3C4CF54D6C12A694E331B7A27040C722FA017BB6FCEC",
            KissKHSite.computeKkey("episode", 1),
        )
        assertEquals(
            "2834D5D0C306C7AF5C28CED1544F3565635C5D866C9C51C3C5D299404CC9786C2FA8537610F503C10247A5FCA8E8E18003B83ED84AE66491BEE6EEBDA8F1AC19A81B814E49C5C9EF04C9836008A3E3C48ADC3419E4DB11D6620A1E45A1435D09BB3CEAC382375E58C05A20817AD54297BE76F01040E8D71812439FCF348E3020",
            KissKHSite.computeKkey("episode", 158024),
        )
        assertEquals(
            "74A2860352B93EC4B072213B9F8E781E968A3CFC386830D62166EFC55CB7479513F3BDBE004F1E30191E81E5C34C2FDD779122D22E6AE5B6425CBF2F231C1DDFD9CD430A331585C69D3C3A0693BD7AA28BA3A122D2D83E3A111C4839E9A626B100923FC32AD24DCE94E0F177962BFE4088AA5A605CE6FC6740509483C3449C0B",
            KissKHSite.computeKkey("sub", 158024),
        )
    }

    @Test fun no_kkey_for_an_unknown_context_or_episode() {
        assertNull(KissKHSite.computeKkey("other", 1))
        assertNull(KissKHSite.computeKkey("episode", 0))
        assertEquals(256, KissKHSite.computeKkey("episode", 999_999)?.length)
        // A payload that pads past 256 hex characters is refused, as kkey.js refuses it.
        assertNull(KissKHSite.computeKkey("episode", Int.MAX_VALUE))
    }

    private fun arr(s: String) = Json.parseToJsonElement(s) as JsonArray
    private fun obj(s: String) = Json.parseToJsonElement(s) as JsonObject

    @Test fun the_match_keeps_the_kind_and_needs_a_close_title() {
        val results = arr("""[{"id":1,"title":"Squid Game: The Movie","type":"Movie"},{"id":2,"title":"Squid Game","type":"TVSeries"},{"id":3,"title":"Squid","type":"TVSeries"}]""")
        assertEquals(2, KissKHSite.matchBest(results, listOf("Squid Game"), "tv"))
        assertNull(KissKHSite.matchBest(results, listOf("Squid Game"), "movie"))
        assertNull(KissKHSite.matchBest(arr("""[{"id":4,"title":"Something Else","type":"TVSeries"}]"""), listOf("Squid Game"), "tv"))
        assertNull(KissKHSite.matchBest(arr("""[{"id":"x"},"junk",{"title":"Squid Game"}]"""), listOf("Squid Game"), "tv"))
    }

    @Test fun the_episode_by_its_number_and_the_film_as_the_first() {
        val drama = obj("""{"episodes":[{"id":30,"number":3.0},{"id":10,"number":1}]}""")
        assertEquals(30, KissKHSite.episodeId(drama, 3))
        assertEquals(30, KissKHSite.episodeId(drama, null))
        assertNull(KissKHSite.episodeId(drama, 9))
        assertNull(KissKHSite.episodeId(obj("""{"episodes":"none"}"""), 1))
    }

    @Test fun the_stream_must_be_an_http_address() {
        assertEquals("https://cdn.test/a.m3u8", KissKHSite.mediaUrl("""{"Video":"https://cdn.test/a.m3u8"}"""))
        assertNull(KissKHSite.mediaUrl("""{"Video":"javascript:alert(1)"}"""))
        assertNull(KissKHSite.mediaUrl("not json"))
    }

    @Test fun an_episode_is_found_and_carries_the_sites_referer() = runTest {
        val site = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.startsWith("/api/DramaList/Search?q=Squid%20Game") || path.startsWith("/api/DramaList/Search?q=Squid+Game") ->
                            MockResponse().setBody("""[{"id":7,"title":"Squid Game","type":"TVSeries"}]""")
                        path.startsWith("/api/DramaList/Drama/7") -> MockResponse().setBody("""{"episodes":[{"id":158024,"number":2},{"id":158023,"number":1}]}""")
                        path.startsWith("/api/DramaList/Episode/158024.png") && "kkey=2834D5D0" in path ->
                            MockResponse().setBody("""{"Video":"https://cdn.test/sq/2/master.m3u8"}""")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        try {
            val base = site.url("/").toString().trimEnd('/')
            val source = KissKH(OkHttpClient(), { _, _, _ -> TmdbClient.NamesAndImages("Squid Game", "오징어 게임", 2021, emptySet()) }, base, okhttp3.Dns.SYSTEM)
            val link = (source.find(SourceQuery("tv", 93405, 1, 2)) as SourceResult.Found).links.single()
            assertEquals("KissKH", link.source)
            assertEquals("https://cdn.test/sq/2/master.m3u8", link.url)
            assertEquals(LinkFormat.Hls, link.format)
            assertEquals("$base/", link.headers["Referer"])
            assertEquals(base, link.headers["Origin"])
            assertTrue(source.find(SourceQuery("tv", 93405, 1, 9)) is SourceResult.NotFound)
        } finally { site.shutdown() }
    }
}
