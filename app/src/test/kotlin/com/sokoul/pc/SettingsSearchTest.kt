package com.sokoul.pc

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.sokoul.desktop.data.DesktopDb
import com.sokoul.desktop.data.DesktopPrefs
import com.sokoul.pc.library.SettingsHooks
import com.sokoul.pc.library.SettingsScreen
import com.sokoul.pc.library.settings.SettingsCategory
import com.sokoul.pc.library.settings.SettingsIndex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Search in Settings (openspec settings-redesign, D7 and the settings-search spec). */
class SettingsSearchTest {
    private lateinit var file: File
    private lateinit var db: DesktopDb
    private lateinit var prefs: DesktopPrefs

    @Before fun open() {
        file = File.createTempFile("settings-search", ".db")
        db = DesktopDb(file)
        prefs = DesktopPrefs(db)
        com.sokoul.pc.playback.session.StartLog.open { null }
    }

    @After fun close() {
        db.close()
        file.delete()
    }

    private fun first(query: String) = SettingsIndex.search(query).firstOrNull()?.entry?.rowId

    @Test fun `former and technical names, accents and both languages find the row`() {
        assertEquals("pref-buffer", first("buffer"))
        assertEquals("pref-buffer", first("Mémoire tampon"))
        assertEquals("pref-buffer", first("stabilite de la lecture"))
        assertEquals("pref-screensaver", first("economiseur"))
        assertEquals("pref-screensaver", first("Screensaver"))
        assertEquals("about-clear-cache", first("vider le cache"))
        assertEquals("pref-language", first("langue de l'interface"))
        assertEquals("settings-credentials", first("sources et clés"))
        assertEquals("source-subtitles", first("opensubtitles"))
        assertEquals("source-realdebrid", first("real-debrid"))
        assertEquals("pref-audio", first("doublage"))
        assertTrue(SettingsIndex.search("wifi").isEmpty())
        assertTrue(SettingsIndex.search("   ").isEmpty())
    }

    @Test fun `exact labels come before prefixes and aliases, and hidden or absent rows are never offered`() {
        val hits = SettingsIndex.search("sous-titres")
        assertEquals("pref-subtitles", hits.first().entry.rowId)
        assertTrue(hits.zipWithNext().all { (a, b) -> a.rank <= b.rank })
        assertTrue(SettingsIndex.search("buffer", available = listOf(SettingsCategory.SOURCES)).isEmpty())
        assertTrue(SettingsIndex.search("qui regarde", hidden = setOf("settings-profiles")).isEmpty())
    }

    @Test fun `row ids are unique`() {
        val ids = SettingsIndex.entries.map { it.rowId }
        assertEquals(ids.size, ids.toSet().size)
    }

    /** Settings › TV en direct reads this device's provider: a test one, or none. */
    private fun liveTv(provider: Boolean = true): com.sokoul.pc.live.LiveTvSettings {
        if (provider && db.playlists().isEmpty())
            db.upsertPlaylist(com.sokoul.desktop.data.Playlist(0, "Test", com.sokoul.desktop.data.PlaylistType.M3U, "https://example.test/list", null, null, null, null))
        return com.sokoul.pc.live.LiveTvSettings(db, com.sokoul.pc.live.TvPersonalization(db, com.sokoul.pc.live.TvCatalog(db), { "" })) { false }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun ComposeUiTest.page(provider: Boolean = true) {
        val live = liveTv(provider)
        setContent {
            com.sokoul.pc.ui.ScaledRoot {
                SettingsScreen(
                    FocusRequester(), prefs, onCredentials = {}, onProfiles = {},
                    hooks = SettingsHooks(
                        onDebridTools = {}, menu = listOf("home" to "Home"), liveTv = live, onTvPanel = {},
                        sourceCards = { listOf("iptv", "realdebrid", "subtitles", "mainapi").map { com.sokoul.pc.library.SourceRowInfo(it, it, "") } },
                        onSource = {},
                    ),
                )
            }
        }
        waitForIdle()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun xmltvFindsTheGuideOffsetOnTheLiveTvPage() = runComposeUiTest {
        com.sokoul.pc.i18n.Strings.applyLanguage("fr")
        page()
        onNodeWithTag("settings-search").performClick()
        waitForIdle()
        onNodeWithTag("settings-search-field").performTextInput("XMLTV")
        waitForIdle()
        onNodeWithTag("settings-result-livetv-offset").assertTextContains("Décalage du guide TV").assertTextContains("TV en direct › Fournisseur")
        onNodeWithTag("settings-result-livetv-offset").performScrollTo().performClick()
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNodeWithTag("settings-title").assertTextContains("TV en direct")
        onNodeWithTag("livetv-offset").assertIsFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun withoutAProviderTheLiveTvPageSaysWhereToAddOne() = runComposeUiTest {
        com.sokoul.pc.i18n.Strings.applyLanguage("fr")
        page(provider = false)
        onNodeWithTag("settings-pane-livetv").performClick()
        waitForIdle()
        onNodeWithTag("livetv-none").assertExists()
        onNodeWithTag("pref-live-preview").assertExists()
        onNodeWithTag("settings-search").performClick()
        waitForIdle()
        onNodeWithTag("settings-search-field").performTextInput("xmltv")
        waitForIdle()
        onNodeWithTag("settings-search-none").assertExists()
    }

    /** Every indexed row is drawn on its page: the index and the screens cannot drift apart. */
    @OptIn(ExperimentalTestApi::class)
    @Test fun everyIndexedRowIsOnItsPage() = runComposeUiTest {
        com.sokoul.pc.i18n.Strings.applyLanguage("fr")
        page()
        SettingsIndex.entries.groupBy { it.category }.forEach { (category, rows) ->
            onNodeWithTag("settings-pane-${category.id}").performClick()
            waitForIdle()
            rows.forEach { row -> onNodeWithTag(row.rowId).assertExists("${row.rowId} on ${category.id}") }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun aResultOpensItsRowAndBackReturnsToTheResults() = runComposeUiTest {
        com.sokoul.pc.i18n.Strings.applyLanguage("fr")
        page()
        onNodeWithTag("settings-search").performClick()
        waitForIdle()
        onNodeWithTag("settings-search-field").performTextInput("buffer")
        waitForIdle()
        onNodeWithTag("settings-result-pref-buffer").assertTextContains("Stabilité de la lecture").assertTextContains("Lecture › Image et son")
        onNodeWithTag("settings-result-pref-buffer").performScrollTo().performClick()
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNodeWithTag("settings-title").assertTextContains("Lecture")
        onNodeWithTag("pref-buffer").assertIsFocused()

        onRoot().performKeyInput { pressKey(Key.Escape) }
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNodeWithTag("settings-title").assertTextContains("Rechercher")
        onNodeWithTag("settings-search-field").assertTextContains("buffer")
        onNodeWithTag("settings-result-pref-buffer").assertIsFocused()

        // Back once more closes the search; the category reached by the result stays.
        onRoot().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag("settings-title").assertTextContains("Lecture")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun aQueryWithoutMatchSaysSoWithWordsToTry() = runComposeUiTest {
        com.sokoul.pc.i18n.Strings.applyLanguage("fr")
        page()
        onNodeWithTag("settings-search").performClick()
        waitForIdle()
        onNodeWithTag("settings-search-field").performTextInput("wifi")
        waitForIdle()
        onNodeWithTag("settings-search-none").assertTextContains("Aucun réglage ne correspond à « wifi »", substring = true)
    }
}
