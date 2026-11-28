package com.sokoul.pc.playback.sources

import com.sokoul.desktop.data.PlaybackPrefs
import com.sokoul.iptv.domain.HdrFormat
import com.sokoul.iptv.domain.VideoQuality
import com.sokoul.pc.playback.session.PlayVersion

/**
 * Every rule about the picture in one place: sharpness, HDR, what this device decodes and the owner's limits.
 * 4K broke six times (2026-11) each time a speed or reliability rule was put before these in a comparator;
 * QualityPolicyTest locks the end-to-end choice with the Google TV's real capabilities and default settings.
 */
object QualityPolicy {
    /** Lower is sharper. */
    fun sharpness(q: VideoQuality?): Int = when (q) {
        VideoQuality.UHD_4K -> 0
        VideoQuality.FHD_1080 -> 1
        VideoQuality.HD_720, null -> 2
        VideoQuality.SD -> 3
    }

    fun height(q: VideoQuality?): Int = when (q) {
        VideoQuality.UHD_4K -> 2160
        VideoQuality.FHD_1080 -> 1080
        VideoQuality.HD_720, null -> 720
        VideoQuality.SD -> 480
    }

    /** A 4K this device cannot decode is a last resort; one it decodes stays 4K even on a smaller screen. */
    fun usefulQuality(q: VideoQuality?, caps: DeviceCaps): VideoQuality? =
        if (q == VideoQuality.UHD_4K && !caps.decodes4k) VideoQuality.SD else q

    /** Sharpness as this device can use it, lower first. */
    fun usefulSharpness(v: PlayVersion, caps: DeviceCaps): Int = sharpness(usefulQuality(v.quality, caps))

    /** Rank of a picture format on this device, lower first. A format it cannot show comes after plain SDR. */
    fun pictureRank(hdr: HdrFormat?, caps: DeviceCaps): Int = when (hdr) {
        HdrFormat.DOLBY_VISION -> if (caps.dolbyVision) 0 else 4
        HdrFormat.HDR10 -> if (caps.hdr10) 1 else 3
        null -> 2
    }

    /** SDR first, for a screen that shows no HDR. */
    fun sdrFirstRank(hdr: HdrFormat?): Int = when (hdr) {
        null -> 0
        HdrFormat.HDR10 -> 1
        HdrFormat.DOLBY_VISION -> 2
    }

    /** The maximum quality chosen by the owner is absolute: a 4K above a 1080p limit goes after everything within it. */
    fun aboveQualityLimit(v: PlayVersion, prefs: PlaybackPrefs): Boolean = height(v.quality) > prefs.maxQuality.height

    /**
     * The size limit only orders versions of the same sharpness: a 60 GB 4K remux goes after a 15 GB 4K, never after
     * a 1080p. Checked before the picture, it sent every 4K remux behind any 1080p (the 25 GB default, 2026-11-28).
     */
    fun aboveSizeLimit(v: PlayVersion, prefs: PlaybackPrefs): Boolean = (v.sizeBytes ?: 0) > prefs.maxSize.bytes

    /** The sharpest picture worth waiting for here: what the device decodes, within the owner's maximum quality. */
    fun bestReachable(caps: DeviceCaps, prefs: PlaybackPrefs): VideoQuality =
        if (caps.decodes4k && prefs.maxQuality.height >= height(VideoQuality.UHD_4K)) VideoQuality.UHD_4K
        else if (prefs.maxQuality.height >= height(VideoQuality.FHD_1080)) VideoQuality.FHD_1080
        else VideoQuality.HD_720

    fun sharper(a: PlayVersion, b: PlayVersion): Boolean = sharpness(a.quality) < sharpness(b.quality)
}
