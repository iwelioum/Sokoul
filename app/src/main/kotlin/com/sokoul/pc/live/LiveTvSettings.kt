package com.sokoul.pc.live

import com.sokoul.desktop.data.DesktopDb
import com.sokoul.desktop.data.ProviderCatalog

/**
 * What Settings › TV en direct reads and changes (openspec settings-redesign, task 5.3): how channel up/down travels,
 * favourites first, and the provider's stream format and guide offset. The same stores the TV page's own panels use, so
 * either place shows the other's change.
 */
class LiveTvSettings(
    private val db: DesktopDb,
    private val personal: TvPersonalization,
    private val isKids: () -> Boolean,
) {
    private val catalog = ProviderCatalog(db)
    private val organization = TvOrganization(db, { catalog.playlist() }, isKids)

    /** A provider is set up on this device: without one the page only says where to add it. */
    fun hasProvider(): Boolean = catalog.playlist() != null

    /** The provider's controls are open: not a kids profile, and the parental code unlocked if there is one. */
    fun canManage(): Boolean = hasProvider() && organization.canManage()

    fun zapScope(): TvZapScope = personal.state().zapScope
    fun setZapScope(scope: TvZapScope) = personal.setZapScope(scope)
    fun favoritesFirst(): Boolean = personal.state().favoritesPinned
    fun setFavoritesFirst(on: Boolean) = personal.setPinned(on)

    fun streamFormat(): String = catalog.outputFormat()
    fun setStreamFormat(value: String) { if (canManage()) catalog.setOutputFormat(value) }

    fun guideOffset(): Int = catalog.guideOffsetMinutes()
    /** Shifts the stored guide at once (ProviderCatalog): call off the main thread. */
    fun setGuideOffset(minutes: Int) { if (canManage()) catalog.setGuideOffsetMinutes(minutes.coerceIn(-720, 720)) }

    companion object {
        val FORMATS = listOf("auto", "ts", "m3u8")

        fun formatLabel(value: String): String = when (value) {
            "auto" -> com.sokoul.pc.data.L("Automatic", "Automatique").text()
            "m3u8" -> "HLS"
            else -> "MPEG-TS"
        }

        /** Three hours either way in half hours, plus the current value when it lies further out. */
        fun offsetChoices(current: Int): List<Int> = ((-180..180 step 30).toList() + current).distinct().sorted()

        fun offsetLabel(minutes: Int): String = when {
            minutes == 0 -> com.sokoul.pc.data.L("None", "Aucun").text()
            else -> "${if (minutes > 0) "+" else "−"}${kotlin.math.abs(minutes)} min"
        }

        fun zapLabel(scope: TvZapScope): String = zapScopeLabel(scope)
    }
}
