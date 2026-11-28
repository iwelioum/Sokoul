package com.sokoul.pc

import com.sokoul.pc.playback.session.*
import com.sokoul.pc.playback.sources.*
import com.sokoul.pc.playback.ui.*
import com.sokoul.iptv.domain.AudioLanguage
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.Assert.*

class AnimeSamaSourceTest {
    private val fixture = """[{"name":"Naruto","extractionStatus":"resolved","seasons":[{"name":"OAV","episodes":[{}]},{"name":"Saison 1","episodes":[{},{}]},{"name":"Saison 2","episodes":[{"streaming_links":[{"language":"vf1","players":["https://video.sibnet.ru/shell.php?videoid=1"]},{"language":"vostfr","players":["https://vidmoly.to/embed-1.html","https://unknown.example/embed-1.html"]}]}]}]}]"""
    @Test fun absoluteEpisodeSkipsSpecialsAndKeepsServerRanks() {
        val root = Json.parseToJsonElement(fixture) as JsonArray
        val target = AnimeSamaParse.target(root, listOf("Naruto"), false, 2, 1, 3)!!
        assertEquals(AnimeSamaParse.Target(1, 3, 1), target)
        val links = AnimeSamaParse.links(root, target)
        assertEquals(listOf(AudioLanguage.VF, AudioLanguage.VOSTFR), links.map { it.language })
        assertNull(AnimeSamaParse.target(root, listOf("Boruto"), false, 2, 1, 3))
        assertEquals(AudioLanguage.VF, WebParse.languageOf("vf2"))
        assertEquals(AudioLanguage.VO, WebParse.languageOf("VOENG"))
        assertNull(WebParse.languageOf("default"))
    }
    @Test fun sagaNumbersMapAbsoluteEpisodesWithoutRenumberingSpecials() {
        val first = List(61) { "{}" }.joinToString(",")
        val second = List(82) { "{}" }.joinToString(",")
        val saga = Json.parseToJsonElement("""[{"name":"One Piece","seasons":[{"name":"Saga 1 East Blue [Episode 1 a 61]","episodes":[$first]},{"name":"Saga 2 Alabasta [Episode 62 a 143]","episodes":[$second]}]}]""") as JsonArray
        assertEquals(AnimeSamaParse.Target(1, 2, 1), AnimeSamaParse.target(saga, listOf("One Piece"), false, 2, 1, 62))
        val explicit = Json.parseToJsonElement("""[{"name":"One Piece","seasons":[{"name":"OAV","number":1,"episodes":[{}]},{"name":"East Blue","number":1,"episodes":[$first]},{"name":"East Blue alternate","number":1,"episodes":[$first]},{"name":"Films","number":2,"episodes":[{}]},{"name":"Alabasta","number":2,"episodes":[$second]}]}]""") as JsonArray
        assertEquals(AnimeSamaParse.Target(1, 5, 1), AnimeSamaParse.target(explicit, listOf("One Piece"), false, 2, 1, 62))
        assertEquals(AnimeSamaParse.Target(1, 5, 1), AnimeSamaParse.target(explicit, listOf("One Piece"), false, 2, 1, null))
    }
    @Test fun aSeasonSplitInPartsKeepsEveryPartInTheCount() {
        val twelve = List(12) { "{}" }.joinToString(",")
        val root = Json.parseToJsonElement("""[{"name":"Frieren","seasons":[{"name":"Saison 1","episodes":[$twelve]},{"name":"Saison 1 Partie 2","episodes":[$twelve]},{"name":"Saison 2","episodes":[$twelve]}]}]""") as JsonArray
        // Absolute 14 is the second part's 2nd episode; absolute 25 the first of season 2.
        assertEquals(AnimeSamaParse.Target(1, 2, 2), AnimeSamaParse.target(root, listOf("Frieren"), false, 1, 14, 14))
        assertEquals(AnimeSamaParse.Target(1, 3, 1), AnimeSamaParse.target(root, listOf("Frieren"), false, 2, 1, 25))
        // Without an absolute number, the season's own numbering runs across its parts.
        assertEquals(AnimeSamaParse.Target(1, 2, 2), AnimeSamaParse.target(root, listOf("Frieren"), false, 1, 14, null))
    }
    @Test fun filmsRequireAnIdentifiableEpisodeAndMissingMapsYieldNoLinks() {
        val root = Json.parseToJsonElement("""[{"name":"Example","seasons":[{"name":"Films","episodes":[{"name":"Film A"},{"name":"Film B"}]}]}]""") as JsonArray
        assertNull(AnimeSamaParse.target(root, listOf("Example"), true, null, null, null))
        assertEquals(AnimeSamaParse.Target(1, 1, 2), AnimeSamaParse.target(root, listOf("Example", "Film B"), true, null, null, null))
        assertTrue(AnimeSamaParse.links(root, AnimeSamaParse.Target(1, 1, 2)).isEmpty())
    }
    @Test fun numberedFrenchDubPagesAreFrenchAudioAndVostfrIsNot() {
        val players = listOf("vostfr" to "https://vidmoly.to/embed-1.html", "vf" to "https://vidmoly.to/embed-2.html", "vf2" to "https://video.sibnet.ru/shell.php?videoid=3")
        val links = players.joinToString(",") { (lang, url) -> """{"language":"$lang","players":["$url"]}""" }
        val root = Json.parseToJsonElement("""[{"name":"One Piece","extractionStatus":"resolved","seasons":[{"name":"Saga 1","number":1,"episodes":[{"streaming_links":[$links]}]}]}]""") as JsonArray
        val found = AnimeSamaParse.links(root, AnimeSamaParse.Target(1, 1, 1)).associate { it.url to it.language }
        assertEquals(AudioLanguage.VOSTFR, found[players[0].second])
        assertEquals(AudioLanguage.VF, found[players[1].second])
        assertEquals(AudioLanguage.VF, found[players[2].second])
    }
    @Test fun aWorkTheSiteHasNotReadGivesNoPlayer() {
        val root = Json.parseToJsonElement(fixture.replace("\"extractionStatus\":\"resolved\",", "")) as JsonArray
        assertTrue(AnimeSamaParse.links(root, AnimeSamaParse.Target(1, 3, 1)).isEmpty())
    }
}
