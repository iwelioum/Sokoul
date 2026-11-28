package com.sokoul.pc.library.settings

import com.sokoul.pc.data.L
import java.text.Normalizer

/**
 * One row Settings can jump to (openspec settings-redesign, D7): the category it lives in, its row id (the row's test tag,
 * so a test can check that every entry is really on screen), its label in both languages, the group it sits in, and other
 * words people use for it (former names, technical names).
 */
data class SettingsEntry(
    val category: SettingsCategory,
    val rowId: String,
    val label: L,
    val group: L? = null,
    val aliases: List<String> = emptyList(),
) {
    /** "Lecture › Image et son": where the row is, under its title. */
    fun path(): String = listOfNotNull(category.label.text(), group?.text()).joinToString(" › ")
}

/** A result and how well it matched: lower ranks come first. */
data class SettingsHit(val entry: SettingsEntry, val rank: Int)

object SettingsIndex {
    private val Starting = L("Starting", "Démarrage")
    private val Version = L("Which version", "Quelle version")
    private val Quality = L("Quality and size", "Qualité et taille")
    private val Picture = L("Picture and sound", "Image et son")
    private val Look = L("Look", "Aspect")
    private val Languages = L("Languages", "Langues")
    private val YourSources = L("Your sources", "Vos sources")
    private val Behaviour = L("Behaviour", "Comportement")
    private val Maintenance = L("Maintenance", "Maintenance")

    /** The rows of the settings pages, in reading order. Rows that depend on the device (menu entries, services) are left out. */
    val entries: List<SettingsEntry> = listOf(
        SettingsEntry(SettingsCategory.PROFILE, "settings-profiles", L("Who is watching", "Qui regarde"), aliases = listOf("profile", "profil", "switch profile", "changer de profil")),
        SettingsEntry(SettingsCategory.PROFILE, "pref-profile-prompt", L("Ask at start", "Demander au lancement"), aliases = listOf("profile prompt", "choix du profil", "démarrage")),

        SettingsEntry(SettingsCategory.PLAYBACK, "pref-start", L("Starting playback", "Démarrage de la lecture"), Starting, listOf("start mode", "lancement", "autoplay")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-auto-next", L("Next episode automatically", "Épisode suivant automatique"), Starting, listOf("auto next", "binge", "enchaîner")),
        SettingsEntry(SettingsCategory.LANGUAGES, "pref-audio", L("Audio languages", "Langues audio"), Languages, listOf("audio", "langue", "language", "vf", "vostfr", "dubbing", "doublage", "version")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-origin", L("Preferred source", "Source préférée"), Version, listOf("origin", "origine", "debrid", "streaming")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-best-quality", L("Best quality first", "Meilleure qualité d'abord"), Version, listOf("quality", "qualité", "4k")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-remember-hoster", L("Remember hoster chosen for each source", "Mémoriser le lecteur choisi pour chaque source"), Version, listOf("hoster", "hébergeur", "lecteur")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-service-torrentio", L("Search services", "Services de recherche"), L("Search services", "Services de recherche"), listOf("torrentio", "comet", "addon", "extension")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-source-false-0", L("Movie and series source priorities", "Priorités des sources films et séries"), aliases = listOf("source order", "ordre des sources", "hoster order", "ordre des hébergeurs", "priority")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-source-true-0", L("Anime source priorities", "Priorités des sources anime"), aliases = listOf("anime order", "ordre anime")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-quality", L("Prefer quality up to", "Préférer une qualité jusqu'à"), Quality, listOf("max quality", "qualité maximale", "resolution", "résolution", "1080p", "2160p")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-size", L("Prefer size up to", "Préférer une taille jusqu'à"), Quality, listOf("max size", "taille maximale", "gb", "go", "file size")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-video-format", L("Picture format", "Format de l'image"), Picture, listOf("aspect ratio", "zoom", "format d'image", "16:9")),
        SettingsEntry(SettingsCategory.PLAYBACK, "pref-buffer", L("Playback stability", "Stabilité de la lecture"), Picture, listOf("buffer", "mémoire tampon", "cache", "coupures", "stutter")),

        SettingsEntry(SettingsCategory.LANGUAGES, "pref-sub-size", L("Subtitle size", "Taille des sous-titres"), Look, listOf("subtitles", "sous-titres", "text size", "taille")),
        SettingsEntry(SettingsCategory.LANGUAGES, "pref-sub-color", L("Subtitle colour", "Couleur des sous-titres"), Look, listOf("color", "couleur")),
        SettingsEntry(SettingsCategory.LANGUAGES, "pref-sub-background", L("Subtitle background", "Fond des sous-titres"), Look, listOf("background", "fond", "box", "opacity")),
        SettingsEntry(SettingsCategory.LANGUAGES, "pref-sub-position", L("Subtitle position", "Position des sous-titres"), Look, listOf("position", "hauteur")),
        SettingsEntry(SettingsCategory.LANGUAGES, "pref-sub-font", L("Subtitle font", "Police des sous-titres"), Look, listOf("font", "police", "typeface")),
        SettingsEntry(SettingsCategory.LANGUAGES, "pref-subtitles", L("Subtitles", "Sous-titres"), Languages, listOf("subtitle language", "langue des sous-titres", "srt", "captions")),
        SettingsEntry(SettingsCategory.LANGUAGES, "pref-sub-reset", L("Reset the default style", "Rétablir le style par défaut"), aliases = listOf("reset subtitles", "réinitialiser les sous-titres")),

        SettingsEntry(SettingsCategory.DISPLAY, "pref-home-rows", L("Home rows", "Rangées de l'accueil"), aliases = listOf("rows", "rangées", "home", "accueil", "catalogue")),
        SettingsEntry(SettingsCategory.DISPLAY, "pref-auto-trailers", L("Automatic trailers", "Bandes-annonces automatiques"), Behaviour, listOf("trailers", "bande-annonce", "autoplay video")),
        SettingsEntry(SettingsCategory.DISPLAY, "pref-screensaver", L("Screensaver", "Économiseur d'écran"), Behaviour, listOf("screen saver", "veille", "ambient")),
        SettingsEntry(SettingsCategory.DISPLAY, "accent-name", L("Accent colour", "Couleur d'accent"), aliases = listOf("accent", "theme", "thème", "colour", "couleur")),

        SettingsEntry(SettingsCategory.LIVE_TV, "livetv-zap", L("Channel up / down", "Chaîne suivante / précédente"), L("Zapping", "Zapping"), listOf("zapping", "zap", "channel up", "chaîne suivante")),
        SettingsEntry(SettingsCategory.LIVE_TV, "livetv-favorites", L("Favorites first", "Favoris en tête"), L("Guide", "Guide"), listOf("favourites", "favoris", "pinned")),
        SettingsEntry(SettingsCategory.LIVE_TV, "pref-live-preview", L("Channel preview", "Aperçu des chaînes"), L("Guide", "Guide"), listOf("live preview", "aperçu en direct", "preview")),
        SettingsEntry(SettingsCategory.LIVE_TV, "livetv-organize", L("Organize groups and channels", "Organiser les groupes et les chaînes"), L("Guide", "Guide"), listOf("parental code", "code parental", "hide channels", "masquer", "groups", "groupes")),
        SettingsEntry(SettingsCategory.LIVE_TV, "livetv-format", L("Live stream format", "Format du direct"), L("Provider", "Fournisseur"), listOf("stream format", "format du flux", "mpeg-ts", "ts", "hls", "m3u8")),
        SettingsEntry(SettingsCategory.LIVE_TV, "livetv-offset", L("TV guide offset", "Décalage du guide TV"), L("Provider", "Fournisseur"), listOf("xmltv", "epg", "guide offset", "décalage", "fuseau", "timezone")),
        SettingsEntry(SettingsCategory.LIVE_TV, "livetv-account", L("Subscription and guide", "Abonnement et guide"), L("Provider", "Fournisseur"), listOf("subscription", "abonnement", "iptv", "xtream", "expiration", "refresh guide", "actualiser le guide")),

        SettingsEntry(SettingsCategory.SOURCES, "settings-credentials", L("Credentials and API keys", "Identifiants et clés API"), aliases = listOf("keys", "clés", "api key", "tmdb", "token", "expert keys", "clés expertes", "sources and keys", "sources et clés", "accounts", "comptes")),
        // The first launch's cards, as rows of Content sources (task 5.2).
        SettingsEntry(SettingsCategory.SOURCES, "source-iptv", L("TV channels", "Chaînes TV"), YourSources, listOf("iptv", "m3u", "xtream", "subscription", "abonnement", "playlist")),
        SettingsEntry(SettingsCategory.SOURCES, "source-realdebrid", L("Real-Debrid", "Real-Debrid"), YourSources, listOf("debrid", "rd", "premium")),
        SettingsEntry(SettingsCategory.SOURCES, "source-subtitles", L("Subtitle accounts", "Comptes de sous-titres"), YourSources, listOf("opensubtitles", "subdl")),
        SettingsEntry(SettingsCategory.SOURCES, "source-mainapi", L("Sokoul server", "Serveur Sokoul"), YourSources, listOf("server", "serveur", "address", "adresse")),

        SettingsEntry(SettingsCategory.INTERFACE_LANGUAGE, "pref-language", L("Language", "Langue"), aliases = listOf("interface language", "langue de l'interface", "english", "français", "locale")),

        SettingsEntry(SettingsCategory.TOOLS, "settings-debrid-tools", L("Unlock a download link", "Débrider un lien de téléchargement"), aliases = listOf("debrid", "débrider", "unrestrict", "link", "lien")),
        SettingsEntry(SettingsCategory.TOOLS, "about-clear-cache", L("Clear the catalogue cache", "Vider le cache du catalogue"), Maintenance, listOf("cache", "clear", "vider")),
        SettingsEntry(SettingsCategory.TOOLS, "about-forget-failures", L("Forget source failures", "Oublier les échecs des sources"), Maintenance, listOf("failures", "échecs", "errors", "erreurs")),
        SettingsEntry(SettingsCategory.TOOLS, "about-clear-history", L("Erase this profile's watch history", "Effacer l'historique de ce profil"), Maintenance, listOf("history", "historique", "watched", "vu")),
        SettingsEntry(SettingsCategory.TOOLS, "about-reset-display", L("Reset the display settings", "Réinitialiser l'affichage"), Maintenance, listOf("reset", "réinitialiser", "défaut", "default")),
        SettingsEntry(SettingsCategory.TOOLS, "settings-credits", L("Credits", "Crédits"), aliases = listOf("about", "à propos", "licences", "licenses", "attribution")),
    ) + com.sokoul.pc.live.sport.SportLeague.entries.map { league ->
        SettingsEntry(
            SettingsCategory.LIVE_TV, "sport-league-${league.name}", com.sokoul.pc.live.sport.sportLeagueText(league), L("Sport", "Sport"),
            listOf("sport", "competition", "compétition", "football"),
        )
    }

    /** Lower case, accents and punctuation off: "Économiseur d'écran" and "economiseur d ecran" are the same words. */
    fun normalise(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /**
     * The rows matching [query], best first: an exact label, then a label that starts with it, then a word of a label,
     * then an alias, then a label containing it. Both languages are searched; only rows on screen are kept: [available]
     * categories, minus the [hidden] rows (a row that needs a hook this device lacks).
     */
    fun search(query: String, available: Collection<SettingsCategory> = SettingsCategory.entries, hidden: Set<String> = emptySet()): List<SettingsHit> {
        val q = normalise(query)
        if (q.isEmpty()) return emptyList()
        return entries.filter { it.category in available && it.rowId !in hidden }.mapNotNull { e ->
            val labels = listOf(e.label.en, e.label.fr).map(::normalise)
            val aliases = e.aliases.map(::normalise)
            val rank = when {
                labels.any { it == q } -> 0
                labels.any { it.startsWith(q) } -> 1
                labels.any { label -> label.split(' ').any { it.startsWith(q) } } -> 2
                aliases.any { it == q || it.startsWith(q) } -> 3
                labels.any { it.contains(q) } || aliases.any { it.contains(q) } -> 4
                else -> return@mapNotNull null
            }
            SettingsHit(e, rank)
        }.sortedBy { it.rank }
    }
}
