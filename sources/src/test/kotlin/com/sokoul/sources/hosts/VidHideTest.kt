package com.sokoul.sources.hosts

import com.sokoul.sources.LinkFormat
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** VidHide's player pages, in the shapes seen on 2026-11-27 (ids, tokens and CDN names are fake). */
class VidHideTest {
    private val setup = """var uas=[];var links={"hls4":"/stream/FakeToken/abc/1795836200/1/master.m3u8",""" +
        """"hls3":"https://edge.fixture.test/srv/hls3/01/1/demo_h/master.txt",""" +
        """"hls2":"https://edge.fixture.test/hls2/01/1/demo_h/master.m3u8?t=fake&s=1&e=129600&f=1&asn=1"};""" +
        """jwplayer("vplayer").setup({sources:[{file:links.hls4||links.hls3||links.hls2,type:"hls"}],""" +
        """tracks:[{file:"/dl?op=get_slides&length=1&url=https://img.fixture.test/demo0000.jpg",kind:"thumbnails"},""" +
        """{file:"https://subs.fixture.test/vtt/01/1/demo_fre.vtt",label:"French",kind:"captions"},""" +
        """{file:"https://subs.fixture.test/vtt/01/1/demo_eng.vtt",label:"English",kind:"captions"}],abouttext:"VidHide"});"""

    private fun player(script: String) = """<HTML><HEAD><title>Embed</title></HEAD><BODY><div id='vplayer'></div>""" +
        """<script type='text/javascript'>${pack(script)}</script></BODY></HTML>"""

    @Test fun thePackedLinksGiveThePlainMasterAndItsCaptions() = runTest {
        FakeHost().use { host ->
            host.page("/v/demo123", player(setup))
            val media = VidHide(host.fetcher).extract(host.url("/embed/demo123.html")).asMedia()
            assertEquals("https://edge.fixture.test/hls2/01/1/demo_h/master.m3u8?t=fake&s=1&e=129600&f=1&asn=1", media.url)
            assertEquals(LinkFormat.Hls, media.format)
            val origin = host.url("/").toString().trimEnd('/')
            assertEquals("$origin/", media.headers["Referer"])
            assertEquals(origin, media.headers["Origin"])
            assertEquals(
                listOf(
                    HostSubtitle("https://subs.fixture.test/vtt/01/1/demo_fre.vtt", "French", "fr"),
                    HostSubtitle("https://subs.fixture.test/vtt/01/1/demo_eng.vtt", "English", "en"),
                ),
                media.subtitles,
            )
            assertEquals("$origin/", host.requestTo("/v/demo123").getHeader("Referer"))
        }
    }

    @Test fun withoutHls2TheSameSiteMasterIsUsed() = runTest {
        FakeHost().use { host ->
            host.page("/v/demo456", player("""var links={"hls4":"/stream/FakeToken/abc/1/2/master.m3u8"};jwplayer("vplayer").setup({sources:[{file:links.hls4,type:"hls"}]});"""))
            val media = VidHide(host.fetcher).extract(host.url("/v/demo456")).asMedia()
            assertEquals(host.url("/stream/FakeToken/abc/1/2/master.m3u8").toString(), media.url)
        }
    }

    @Test fun aMirrorRedirectsToTheCurrentDomain() = runTest {
        FakeHost().use { host ->
            host.redirect("/v/demo789", host.url("/v/demo789x").toString(), code = 301)
            host.page("/v/demo789x", player(setup))
            val media = VidHide(host.fetcher).extract(host.url("/embed/demo789")).asMedia()
            assertTrue(media.url, media.url.contains("/hls2/"))
        }
    }

    @Test fun deletedRestrictedEmptyAndOddLinks() = runTest {
        FakeHost().use { host ->
            host.page("/v/deleted1", """<div>File is no longer available as it expired or has been deleted.</div>""")
            host.page("/v/limited1", """<p>Video embed restricted for this domain example.test</p>""")
            host.page("/v/empty12", "<html>nothing here</html>")
            host.status("/v/gone123", 404)
            host.silent("/v/slow123")
            val vidHide = VidHide(host.fetcher)
            assertFailed(HostFailure.Removed, vidHide.extract(host.url("/embed/deleted1.html")))
            assertFailed(HostFailure.Blocked, vidHide.extract(host.url("/embed/limited1")))
            assertFailed(HostFailure.NotFound, vidHide.extract(host.url("/v/empty12")))
            assertFailed(HostFailure.Removed, vidHide.extract(host.url("/v/gone123")))
            assertFailed(HostFailure.Timeout, vidHide.extract(host.url("/v/slow123")))
            assertFailed(HostFailure.Unsupported, vidHide.extract(host.url("/embed/bad%20id")))
        }
    }

    @Test fun itClaimsTheVidHideNames() {
        val vidHide = VidHide(PageFetcher(okhttp3.OkHttpClient()))
        listOf(
            "https://minochinos.com/embed/abc123.html", "https://dingtezuni.com/embed/abc123", "https://callistanise.com/v/abc123",
            "https://vidhideplus.com/v/abc123", "https://filelions.to/v/abc123",
        ).forEach { assertTrue(it, vidHide.handles(it.toHttpUrl())) }
        assertFalse(vidHide.handles("https://listeamed.net/e/abc123".toHttpUrl()))
    }
}
