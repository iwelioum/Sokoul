package com.sokoul.pc

import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.pc.playback.session.PlayRequest
import com.sokoul.pc.playback.sources.WebParse
import com.sokoul.pc.playback.sources.StreamProbe
import com.sokoul.pc.playback.sources.WebSources
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceLink
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import com.sokoul.sources.WebSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSourcesTest {
    @Test fun `French subtitles do not make the original Japanese audio a dub`() {
        assertEquals(AudioLanguage.VOSTFR, WebParse.languageOf("VO sous-titrée FR"))
        assertEquals(AudioLanguage.VOSTFR, WebParse.languageOf("Japanese + French subtitles"))
        assertEquals(AudioLanguage.VF, WebParse.languageOf("VF3"))
        assertEquals(AudioLanguage.MULTI, WebParse.languageOf("VF + VO"))
    }

    @Test fun `a film and an episode each ask their own sites in order`() {
        assertEquals("PurStream", com.sokoul.pc.playback.sources.WebOrder.of(PlayRequest("movie", 603, null, null, "The Matrix", null, null)).first())
        assertTrue("VoirDrama" in com.sokoul.pc.playback.sources.WebOrder.of(PlayRequest("tv", 1, 1, 1, "Drama", null, null)))
        assertTrue("VoirDrama" !in com.sokoul.pc.playback.sources.WebOrder.movie)
        // A series without its episode asks nothing.
        assertTrue(com.sokoul.pc.playback.sources.WebOrder.of(PlayRequest("tv", 1, null, null, "Drama", null, null)).isEmpty())
    }

    @Test fun `only a media file is playable, not a page`() {
        assertTrue(com.sokoul.pc.playback.sources.SourceMedia.playable("https://cdn.example/a/master.m3u8"))
        assertTrue(!com.sokoul.pc.playback.sources.SourceMedia.playable("https://embed.example/e/123"))
    }

    @Test
    fun `a source read by the app gives versions from its typed links`() = kotlinx.coroutines.runBlocking {
        val http = okhttp3.OkHttpClient()
        val purstream = object : WebSource {
            override val name = "PurStream"
            override suspend fun find(query: SourceQuery) = SourceResult.Found(listOf(
                SourceLink(name, "pulse | 1080p", "https://cdn.example/a/master.m3u8", AudioLanguage.VF, format = LinkFormat.Hls),
                // A player page goes to the local extractor, which this search has not: it is left out.
                SourceLink(name, "uqload.cx", "https://uqload.cx/embed-x.html", AudioLanguage.VF, format = LinkFormat.Embed),
                SourceLink(name, "page", "https://cdn.example/embed/b.m3u8", null, format = LinkFormat.Hls),
            ))
        }
        val sources = WebSources(StreamProbe(http), localResolver = null, direct = mapOf("PurStream" to purstream))
        assertTrue(sources.configured())
        val found = ArrayList<com.sokoul.pc.playback.session.PlayVersion>()
        sources.find(PlayRequest("movie", 603, null, null, "The Matrix", null, null)) { found += it }
        assertEquals(listOf("PurStream · pulse | 1080p"), found.map { it.name })
        assertEquals(AudioLanguage.VF, found.single().language)
    }
}
