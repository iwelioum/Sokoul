package com.sokoul.sources.hosts

import com.sokoul.sources.LinkFormat
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** StreamWish (`wishonly.site`) player pages, in the shapes seen on 2026-11-27 (ids, tokens and CDN names are fake). */
class StreamWishTest {
    private val playlist = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1078258,RESOLUTION=1440x720\nindex-v1-a1.m3u8\n"

    /** The unpacked setup, its `hls2` on the test server so that it can be asked. */
    private fun setup(hls2: String) = """var uas=[];var links={"hls4":"/stream/FakeToken/abc/1795836200/1/master.m3u8",""" +
        """"hls2":"$hls2","hls3":"https://edge.fixture.test/srv/hls3/01/1/demo_n/master.txt"};""" +
        """jwplayer("vplayer").setup({sources:[{file:links.hls4||links.hls3||links.hls2,type:"hls"}],""" +
        """tracks:[{file:"/dl?op=get_slides&length=1&url=https://img.fixture.test/demo0000.jpg",kind:"thumbnails"}],abouttext:"StreamHG"});"""

    private fun player(script: String) = """<HTML><HEAD><title>Demo</title></HEAD><BODY><div id='vplayer'></div>""" +
        """<script type='text/javascript'>${pack(script)}</script></BODY></HTML>"""

    @Test fun claimsWishonlyOnly() {
        val wish = StreamWish(PageFetcher(OkHttpClient()))
        assertTrue(wish.handles("https://wishonly.site/e/demo123abc".toHttpUrl()))
        assertTrue(wish.handles("https://wishonly.site/d/demo123abc".toHttpUrl()))
        assertFalse(wish.handles("https://callistanise.com/v/demo123abc".toHttpUrl()))
        assertFalse(wish.handles("https://wishonly.example/e/demo123abc".toHttpUrl()))
    }

    @Test fun thePlayersFirstMasterPlaysWithThePartnerAskedForThePage() = runTest {
        FakeHost().use { host ->
            host.page("/e/demo123abc", player(setup(host.url("/hls2/01/1/demo_n/master.m3u8?t=fake&asn=1").toString())))
            host.page("/stream/FakeToken/abc/1795836200/1/master.m3u8", playlist)
            val media = StreamWish(host.fetcher, partner = "https://partner.fixture.test/").extract(host.url("/d/demo123abc")).asMedia()
            assertEquals(host.url("/stream/FakeToken/abc/1795836200/1/master.m3u8").toString(), media.url)
            assertEquals(LinkFormat.Hls, media.format)
            val origin = host.url("/").toString().trimEnd('/')
            assertEquals("$origin/", media.headers["Referer"])
            assertEquals(origin, media.headers["Origin"])
            assertEquals("https://partner.fixture.test/", host.requestTo("/e/demo123abc").getHeader("Referer"))
            assertEquals("$origin/", host.requestTo("/stream/FakeToken/abc/1795836200/1/master.m3u8").getHeader("Referer"))
        }
    }

    @Test fun anEmptyFirstMasterGivesWayToTheCdnOne() = runTest {
        FakeHost().use { host ->
            val hls2 = host.url("/hls2/01/1/demo_n/master.m3u8?t=fake&asn=1").toString()
            host.page("/e/demo123abc", player(setup(hls2)))
            // As served on 2026-11-27 for one file: `hls4` answered 200 with an empty body.
            host.page("/stream/FakeToken/abc/1795836200/1/master.m3u8", "")
            host.page("/hls2/01/1/demo_n/master.m3u8", playlist)
            val media = StreamWish(host.fetcher).extract(host.url("/e/demo123abc")).asMedia()
            assertEquals(hls2, media.url)
        }
    }

    @Test fun mastersThatAllFailGiveTheFirstFailure() = runTest {
        FakeHost().use { host ->
            host.page("/e/demo123abc", player(setup(host.url("/hls2/01/1/demo_n/master.m3u8?t=fake").toString())))
            host.silent("/stream/FakeToken/abc/1795836200/1/master.m3u8")
            host.status("/hls2/01/1/demo_n/master.m3u8", 504)
            assertFailed(HostFailure.Timeout, StreamWish(host.fetcher).extract(host.url("/e/demo123abc")))
        }
    }

    @Test fun deletedRestrictedEmptyAndOddLinks() = runTest {
        FakeHost().use { host ->
            host.page("/e/gone123abc", "<div>File is no longer available as it expired or has been deleted.</div>")
            host.page("/e/restricted12", "<main><div>Video embed restricted for this domain</div></main>")
            host.page("/e/noplayer123", "<html><body>Please turn off AdBlock</body></html>")
            host.status("/e/refused1234", 403)
            val wish = StreamWish(host.fetcher)
            assertFailed(HostFailure.Removed, wish.extract(host.url("/e/gone123abc")))
            assertFailed(HostFailure.Blocked, wish.extract(host.url("/e/restricted12")))
            assertFailed(HostFailure.NotFound, wish.extract(host.url("/e/noplayer123")))
            assertFailed(HostFailure.Blocked, wish.extract(host.url("/e/refused1234")))
            assertFailed(HostFailure.Unsupported, wish.extract(host.url("/e/x")))
        }
    }
}
