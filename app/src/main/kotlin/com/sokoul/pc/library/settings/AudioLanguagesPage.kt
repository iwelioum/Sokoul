package com.sokoul.pc.library.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.sokoul.desktop.data.AudioFallback
import com.sokoul.desktop.data.AudioIntent
import com.sokoul.desktop.data.DesktopPrefs
import com.sokoul.pc.data.L
import com.sokoul.pc.library.AUDIO_LANGUAGE_CHOICES
import com.sokoul.pc.library.ChoiceRow
import com.sokoul.pc.library.RowGroup
import com.sokoul.pc.library.audioEntryName
import com.sokoul.pc.library.settingsRowRest
import com.sokoul.pc.theme.Palette
import com.sokoul.pc.theme.Type
import com.sokoul.pc.ui.Label

/** The sub-page id of the audio languages, under Languages and subtitles (settings-navigation spec). */
const val AUDIO_LANGUAGES_PAGE = "audio-languages"

/** Its title, also the last step of the breadcrumb. */
val AudioLanguagesTitle = L("Audio languages", "Langues audio")

/**
 * The audio languages wanted, in order (book section 3): the first one a version offers is played. Inside the settings
 * panel (task 5.1): the order is a reorderable list, a lifted language can be removed (one always stays), the
 * languages not chosen are listed below to add, and the last row says what happens when none matches.
 */
@Composable
fun AudioLanguagesPage(prefs: DesktopPrefs) {
    var intent by remember { mutableStateOf(prefs.audioIntent) }
    fun save(next: AudioIntent) {
        intent = next
        prefs.audioIntent = next
    }
    Label(
        L(
            "The first language a version offers is played. Original audio is the language the work was made in. Every version and track stays available in the player.",
            "La première langue qu'une version propose est lue. L'audio original est la langue dans laquelle l'œuvre a été faite. Toutes les versions et pistes restent disponibles dans le lecteur.",
        ).text(),
        Type.Body, Palette.Secondary, Modifier.padding(start = 30.dp, end = 30.dp, bottom = 6.dp),
    )
    RowGroup(L("In this order", "Dans cet ordre").text()) {
        ReorderList(
            intent.languages, "audio-language", ::audioEntryName,
            onRemove = { entry -> if (intent.languages.size > 1) save(intent.copy(languages = intent.languages - entry)) },
            canRemove = { intent.languages.size > 1 },
        ) { save(intent.copy(languages = it)) }
    }
    RowGroup {
        ChoiceRow(
            L("If no language matches", "Si aucune langue ne correspond").text(),
            "audio-language-fallback", AudioFallback.entries, intent.fallback,
            { fallback ->
                when (fallback) {
                    AudioFallback.EngineDefault -> L("Play the file's own track", "Lire la piste du fichier").text()
                    AudioFallback.Ask -> L("Ask me", "Me demander").text()
                }
            },
        ) { save(intent.copy(fallback = it)) }
    }
    val more = (listOf(AudioIntent.ORIGINAL) + AUDIO_LANGUAGE_CHOICES).filterNot { it in intent.languages }
    if (more.isNotEmpty()) RowGroup(L("Add a language", "Ajouter une langue").text()) {
        more.forEach { entry ->
            com.sokoul.pc.ui.PanelOption(
                audioEntryName(entry), Modifier.testTag("audio-language-add-$entry"),
                requester = remember(entry) { FocusRequester() }, restFill = settingsRowRest(), nacre = true,
                trailing = { ink, _ -> Icon(Icons.Filled.Add, null, Modifier.size(28.dp), tint = ink.copy(alpha = 0.6f)) },
            ) { save(intent.copy(languages = intent.languages + entry)) }
        }
    }
}
