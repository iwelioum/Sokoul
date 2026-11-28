package com.sokoul.sources.hosts

import com.sokoul.sources.LinkFormat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Mail.ru's player pages and meta documents, in the shapes seen on 2026-11-27 (ids, signatures and names are fake). */
class MailRuTest {
    private fun meta(vararg videos: Pair<String, String>) = """{"version":3,"service":"mail","provider":"ugc",
        "meta":{"id":"1000000000000000001","title":"x","duration":3582},
        "videos":[${videos.joinToString(",") { (key, url) -> """{"key":"$key","url":"$url","seekSchema":3}""" }}],
        "flags":1,"region":225}"""

    @Test fun aNumericEmbedAsksItsMetaDocumentAndTakesTheBestQuality() = runTest {
        FakeHost().use { host ->
            host.page(
                "/+/video/meta/1000000000000000001",
                meta(
                    "360p" to "//cdn.fixture.test/v/1.mp4?expire_at=1&sign=fake360",
                    "720p" to "//cdn.fixture.test/hv/1.mp4?expire_at=1&sign=fake720",
                ),
            )
            val embed = host.url("/video/embed/1000000000000000001")
            val media = MailRu(host.fetcher).extract(embed).asMedia()
            assertEquals("http://cdn.fixture.test/hv/1.mp4?expire_at=1&sign=fake720", media.url)
            assertEquals(LinkFormat.File, media.format)
            assertEquals("https://my.mail.ru/", media.headers["Referer"])
            assertEquals(embed.toString(), host.requestTo("/+/video/meta/1000000000000000001").getHeader("Referer"))
            // The embed page itself is never needed for a numeric link.
            assertEquals(1, host.requests.size)
        }
    }

    @Test fun anotherLinkShapeIsReadThroughThePagesMetadataUrl() = runTest {
        FakeHost().use { host ->
            host.page(
                "/mail/someone/video/_myvideo/7.html",
                """<script>{"video": {"metaUrl": "\/+\/video\/meta\/77", "id": 7}, "related": [{"metaUrl": "\/+\/video\/meta\/-9"}]}</script>""",
            )
            host.page("/+/video/meta/77", meta("480p" to "//cdn.fixture.test/v/77.mp4?sign=fake"))
            val media = MailRu(host.fetcher).extract(host.url("/mail/someone/video/_myvideo/7.html")).asMedia()
            assertEquals("http://cdn.fixture.test/v/77.mp4?sign=fake", media.url)
        }
    }

    @Test fun goneVideosEmptyListsOddAnswersAndForeignMetaAddresses() = runTest {
        FakeHost().use { host ->
            host.page("/+/video/meta/1", """{"error":"video_not_found","error_description":"Video 1 not found"}""", code = 404)
            host.page("/+/video/meta/2", """{"error":"video_not_found"}""")
            host.page("/+/video/meta/3", meta())
            host.page("/+/video/meta/4", "<html>maintenance</html>")
            host.page("/mail/a/video/_myvideo/5.html", "<html>no player</html>")
            host.page("/mail/a/video/_myvideo/6.html", """{"metadataUrl":"https://meta.example/+/video/meta/6"}""")
            host.silent("/+/video/meta/8")
            val mailRu = MailRu(host.fetcher)
            assertFailed(HostFailure.Removed, mailRu.extract(host.url("/video/embed/1")))
            assertFailed(HostFailure.Removed, mailRu.extract(host.url("/video/embed/2")))
            assertFailed(HostFailure.NotFound, mailRu.extract(host.url("/video/embed/3")))
            assertFailed(HostFailure.HostChanged, mailRu.extract(host.url("/video/embed/4")))
            assertFailed(HostFailure.NotFound, mailRu.extract(host.url("/mail/a/video/_myvideo/5.html")))
            assertFailed(HostFailure.HostChanged, mailRu.extract(host.url("/mail/a/video/_myvideo/6.html")))
            assertFailed(HostFailure.Timeout, mailRu.extract(host.url("/video/embed/8")))
        }
    }

    @Test fun theBestVideoIsTheHighestNumberedKey() {
        assertEquals("//b/2.mp4", MailRu.bestVideo(meta("360p" to "//a/1.mp4", "1080p" to "//b/2.mp4", "720p" to "//c/3.mp4")))
        assertEquals(null, MailRu.bestVideo(meta()))
    }
}
