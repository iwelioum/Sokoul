package com.sokoul.pc

import com.sokoul.desktop.data.AudioIntent
import com.sokoul.desktop.data.MaxQuality
import com.sokoul.desktop.data.MaxSize
import com.sokoul.desktop.data.PlaybackPrefs
import com.sokoul.desktop.data.StartMode
import com.sokoul.iptv.domain.AudioLanguage
import com.sokoul.iptv.domain.HdrFormat
import com.sokoul.iptv.domain.VideoQuality
import com.sokoul.pc.playback.session.PlayVersion
import com.sokoul.pc.playback.session.Readiness
import com.sokoul.pc.playback.session.VersionOrigin
import com.sokoul.pc.playback.sources.DeviceCaps
import com.sokoul.pc.playback.sources.QualityPolicy
import com.sokoul.pc.playback.sources.SourcePreferenceOrder
import com.sokoul.pc.playback.sources.SourcePreferences
import com.sokoul.pc.playback.sources.StartPolicy
import com.sokoul.pc.playback.sources.VersionRanking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The 4K choice end to end, with the Google TV Streamer's real capabilities (TCL 3840x2160, HDR10, no Dolby Vision,
 * c2.mtk.hevc.decoder) and the TV's default settings. Each case names the change that once broke 4K.
 */
class QualityPolicyTest {
    private val gb = 1_000_000_000L
    private val googleTv = DeviceCaps(hdr10 = true, dolbyVision = false, maxHeight = 2160, decodes4k = true)
    /** The TV's defaults: start "ready first", best quality first (on for TV), 25 GB size limit, French then original. */
    private val tvDefaults = PlaybackPrefs(
        startMode = StartMode.ReadyFirst,
        maxSize = MaxSize.G25,
        maxQuality = MaxQuality.P2160,
        intent = AudioIntent(listOf("fr", AudioIntent.ORIGINAL)),
        bestQualityFirst = true,
    )

    private fun v(
        key: String,
        q: VideoQuality?,
        size: Long? = 8 * gb,
        readiness: Readiness = Readiness.Unknown,
        origin: VersionOrigin = VersionOrigin.Debrid,
        lang: AudioLanguage? = AudioLanguage.MULTI,
        hdr: HdrFormat? = null,
    ) = PlayVersion(key, origin, key, lang, q, hdr, sizeBytes = size, readiness = readiness, open = { _, _ -> error("not opened") })

    /** Exactly what PlaybackSession.rank does. */
    private fun choose(versions: List<PlayVersion>, prefs: PlaybackPrefs = tvDefaults, caps: DeviceCaps = googleTv): List<String> {
        val ranked = VersionRanking.rank(versions, prefs, true, prefs.startMode != StartMode.WaitBest && !prefs.bestQualityFirst, caps)
        return SourcePreferences.rank(ranked, { SourcePreferenceOrder() }, prefs, true, caps, { null }, { false }).map { it.key }
    }

    @Test fun a_4k_remux_above_the_size_limit_still_goes_before_a_1080p() {
        // The 25 GB limit was checked before the picture: every 4K remux went behind any 1080p (2026-11-28).
        val remux = v("4k-remux-60gb", VideoQuality.UHD_4K, size = 60 * gb)
        val fhd = v("1080p-8gb", VideoQuality.FHD_1080, size = 8 * gb)
        assertEquals("4k-remux-60gb", choose(listOf(fhd, remux)).first())
    }

    @Test fun a_1080p_in_the_account_does_not_jump_ahead_of_an_unchecked_4k() {
        // Readiness before the picture ("ready first") kept the 1080p in the account first.
        val held = v("1080p-ready", VideoQuality.FHD_1080, readiness = Readiness.Ready)
        val uhd = v("4k-unknown", VideoQuality.UHD_4K, readiness = Readiness.Unknown)
        assertEquals(listOf("4k-unknown", "1080p-ready"), choose(listOf(held, uhd)))
    }

    @Test fun the_size_limit_only_orders_versions_of_the_same_sharpness() {
        val bigReady = v("4k-60gb-ready", VideoQuality.UHD_4K, size = 60 * gb, readiness = Readiness.Ready)
        val small = v("4k-15gb", VideoQuality.UHD_4K, size = 15 * gb)
        val big = v("4k-60gb", VideoQuality.UHD_4K, size = 60 * gb)
        // At 4K, what is in the account first, then the size within the limit.
        assertEquals(listOf("4k-60gb-ready", "4k-15gb", "4k-60gb"), choose(listOf(big, small, bigReady)))
    }

    @Test fun hdr10_4k_goes_before_sdr_1080p_on_an_hdr_set() {
        val uhdHdr = v("4k-hdr10", VideoQuality.UHD_4K, hdr = HdrFormat.HDR10)
        val fhd = v("1080p-sdr", VideoQuality.FHD_1080)
        assertEquals("4k-hdr10", choose(listOf(fhd, uhdHdr)).first())
    }

    @Test fun dolby_vision_goes_after_hdr10_where_it_does_not_play_but_before_1080p() {
        val dv = v("4k-dv", VideoQuality.UHD_4K, hdr = HdrFormat.DOLBY_VISION)
        val hdr10 = v("4k-hdr10", VideoQuality.UHD_4K, hdr = HdrFormat.HDR10)
        val fhd = v("1080p", VideoQuality.FHD_1080)
        assertEquals(listOf("4k-hdr10", "4k-dv", "1080p"), choose(listOf(fhd, dv, hdr10)))
    }

    @Test fun a_4k_the_device_decodes_stays_first_on_a_720p_set() {
        // usefulQuality once brought 4K down to the screen's height.
        val hdSet = googleTv.copy(hdr10 = false, maxHeight = 720)
        assertEquals("4k", choose(listOf(v("1080p", VideoQuality.FHD_1080), v("4k", VideoQuality.UHD_4K)), caps = hdSet).first())
    }

    @Test fun a_device_that_cannot_decode_4k_gets_the_1080p() {
        val stick = googleTv.copy(decodes4k = false, maxHeight = 1080)
        assertEquals("1080p", choose(listOf(v("4k", VideoQuality.UHD_4K), v("1080p", VideoQuality.FHD_1080)), caps = stick).first())
    }

    @Test fun a_web_link_never_goes_before_a_real_debrid_4k() {
        // Web links ranked "Likely" once went before the Torrentio results not yet checked.
        val web = v("web-1080p", VideoQuality.FHD_1080, size = null, readiness = Readiness.Likely, origin = VersionOrigin.Web)
        val uhd = v("rd-4k", VideoQuality.UHD_4K)
        assertEquals("rd-4k", choose(listOf(web, uhd)).first())
    }

    @Test fun a_preferred_site_never_lifts_a_1080p_above_a_4k() {
        val site = v("FStream · uqload", VideoQuality.FHD_1080, size = null, readiness = Readiness.Likely, origin = VersionOrigin.Web)
        val uhd = v("rd-4k", VideoQuality.UHD_4K, size = 40 * gb)
        assertEquals("rd-4k", choose(listOf(site, uhd)).first())
    }

    @Test fun the_owners_maximum_quality_is_absolute() {
        val capped = tvDefaults.copy(maxQuality = MaxQuality.P1080)
        assertEquals("1080p", choose(listOf(v("4k", VideoQuality.UHD_4K), v("1080p", VideoQuality.FHD_1080)), capped).first())
        assertEquals(VideoQuality.FHD_1080, QualityPolicy.bestReachable(googleTv, capped))
        assertEquals(VideoQuality.UHD_4K, QualityPolicy.bestReachable(googleTv, tvDefaults))
    }

    @Test fun the_wanted_language_still_comes_before_the_picture() {
        val vo4k = v("4k-vo", VideoQuality.UHD_4K, lang = AudioLanguage.VO)
        val vf1080 = v("1080p-vf", VideoQuality.FHD_1080, lang = AudioLanguage.VF)
        assertEquals("1080p-vf", choose(listOf(vo4k, vf1080)).first())
    }

    @Test fun the_pc_without_best_quality_first_also_keeps_a_big_4k_before_a_1080p() {
        val pc = tvDefaults.copy(bestQualityFirst = false)
        val remux = v("4k-remux", VideoQuality.UHD_4K, size = 60 * gb, readiness = Readiness.Ready)
        val fhd = v("1080p", VideoQuality.FHD_1080, readiness = Readiness.Ready)
        assertEquals("4k-remux", choose(listOf(fhd, remux), pc, DeviceCaps.Pc).first())
    }

    @Test fun the_preferred_source_web_puts_the_sites_first_and_automatic_keeps_real_debrid_first() {
        val web = v("web", VideoQuality.FHD_1080, size = null, readiness = Readiness.Likely, origin = VersionOrigin.Web)
        val rd = v("rd", VideoQuality.FHD_1080)
        assertEquals("rd", choose(listOf(web, rd)).first())
        assertEquals("web", choose(listOf(rd, web), tvDefaults.copy(origin = com.sokoul.desktop.data.PreferredOrigin.Web)).first())
    }

    @Test fun the_start_and_the_race_go_to_the_4k() {
        val uhdA = v("4k-a", VideoQuality.UHD_4K, size = 50 * gb)
        val uhdB = v("4k-b", VideoQuality.UHD_4K, size = 20 * gb)
        val fhd = v("1080p", VideoQuality.FHD_1080, readiness = Readiness.Likely)
        val ranked = VersionRanking.rank(listOf(fhd, uhdA, uhdB), tvDefaults, true, false, googleTv)
        assertEquals("4k-b", StartPolicy.next(ranked, tvDefaults.startMode, emptySet(), emptySet(), emptySet())?.version?.key)
        // The quickest link, often a 1080p, once won the race against the 4K.
        val race = StartPolicy.race(ranked, tvDefaults.startMode, emptySet(), emptySet(), emptySet(), emptySet(), size = 3, sameQuality = true)
        assertEquals(listOf("4k-b", "4k-a"), race.map { it.key })
    }
}
