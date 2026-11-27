package com.sokoul.pc.library.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.sokoul.pc.data.L
import com.sokoul.pc.theme.Corners
import com.sokoul.pc.theme.Palette
import com.sokoul.pc.theme.PanelType
import com.sokoul.pc.ui.Label
import com.sokoul.pc.ui.PanelMetrics
import kotlinx.coroutines.delay

/**
 * Search in Settings (openspec settings-redesign, D7 and the `settings-search` spec): the query, the rows opened from it
 * (shown again when the query is empty), and the row to reach once its page is on screen.
 */
class SettingsSearchState {
    var open by mutableStateOf(false)
    var query by mutableStateOf("")
    /** The row a result asked for; the row itself clears it once reached. */
    var target by mutableStateOf<String?>(null)
    /** Rows not drawn on this device or for this profile: never offered as results. */
    var hidden by mutableStateOf<Set<String>>(emptySet())
    /** Asked to type (OK on "Rechercher"): the field takes the focus. Only reaching the row shows the panel, keyboard closed. */
    var typing by mutableStateOf(false)
    /** Set while the person is on a page reached from a result: Back returns to the results instead of leaving. */
    var returnTo by mutableStateOf<SettingsEntry?>(null)
    val recent = mutableStateListOf<SettingsEntry>()

    fun openResult(entry: SettingsEntry, nav: SettingsNavigation) {
        recent.remove(entry)
        recent.add(0, entry)
        while (recent.size > 5) recent.removeAt(recent.lastIndex)
        open = false
        returnTo = entry
        nav.select(entry.category)
        target = entry.rowId
    }

    /** Back from a page reached by a result: true when it went back to the results. */
    fun backToResults(): Boolean {
        if (returnTo == null) return false
        open = true
        return true
    }

    /** The person chose a category themselves: the way back to the results ends there. */
    fun leave() {
        open = false
        returnTo = null
    }
}

val LocalSettingsSearch = staticCompositionLocalOf<SettingsSearchState?> { null }

/** The settings stack, for a row that opens a sub-page (Languages and subtitles › Audio languages). */
val LocalSettingsNav = staticCompositionLocalOf<SettingsNavigation?> { null }

/**
 * Makes a settings row the place a search result lands: when its [tag] is the target, the row is brought into view and
 * takes the focus (remote, keyboard) or, on a touch tablet where nothing is lit, shows a silver outline for 1.2 s.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.settingsTarget(tag: String?, requester: FocusRequester): Modifier {
    val search = LocalSettingsSearch.current ?: return this
    val bring = remember { BringIntoViewRequester() }
    var marked by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val hit = tag != null && search.target == tag
    // The target is cleared last: clearing it earlier recomposes with hit = false and cancels this effect midway.
    LaunchedEffect(hit) {
        if (!hit) return@LaunchedEffect
        delay(60) // the page has just been laid out
        // A margin of two rows above and below: the row lands well inside the panel, not cut by its edge.
        val margin = size.height * 2f
        runCatching { bring.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -margin, size.width.toFloat(), size.height + margin)) }
        if (com.sokoul.pc.ui.Form.tablet) marked = true else runCatching { requester.requestFocus() }
        search.target = null
    }
    LaunchedEffect(marked) {
        if (!marked) return@LaunchedEffect
        delay(1_200)
        marked = false
    }
    return this.onSizeChanged { size = it }.bringIntoViewRequester(bring)
        .then(if (marked) Modifier.border(2.dp, Color(0xCCD8D8DE), RoundedCornerShape(Corners.Row)) else Modifier)
}

private object SearchCopy {
    val title = L("Search", "Rechercher")
    val hint = L("A setting, e.g. subtitles", "Un réglage, par ex. sous-titres")
    val recent = L("Recent", "Récents")
    val empty = L(
        "Type a word: “subtitles”, “quality”, “language”, “cache”…",
        "Tapez un mot : « sous-titres », « qualité », « langue », « cache »…",
    )
    fun none(q: String) = L(
        "No setting matches “$q”. Try another word, such as “subtitles”, “quality” or “language”.",
        "Aucun réglage ne correspond à « $q ». Essayez un autre mot, par exemple « sous-titres », « qualité » ou « langue ».",
    )
}

val SearchLabel get() = SearchCopy.title
val SearchIcon get() = Icons.Filled.Search

/**
 * The search page inside the panel: the field, then the results (label, and where the row is). An empty query shows the
 * rows opened recently; a query without a match says so with words to try. Coming back from a result focuses it again.
 */
@Composable
fun SettingsSearchPanel(search: SettingsSearchState, nav: SettingsNavigation, available: Collection<SettingsCategory>) {
    val field = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hits = remember(search.query, available, search.hidden) { SettingsIndex.search(search.query, available, search.hidden).map { it.entry } }
    val shown = if (search.query.isBlank()) search.recent.filter { it.category in available && it.rowId !in search.hidden } else hits
    val back = search.returnTo
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = PanelMetrics.RowHeight).padding(bottom = 6.dp)
                .background(Color(0x14FFFFFF), RoundedCornerShape(Corners.Row))
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0x26FFFFFF), RoundedCornerShape(Corners.Row))
                .padding(horizontal = PanelMetrics.RowPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Icon(Icons.Filled.Search, null, tint = Palette.Secondary, modifier = Modifier.size(32.dp))
            Box(Modifier.weight(1f)) {
                if (search.query.isEmpty()) Label(SearchCopy.hint.text(), PanelType.Option, Color(0x66FFFFFF), maxLines = 1)
                BasicTextField(
                    value = search.query,
                    onValueChange = { search.query = it },
                    singleLine = true,
                    interactionSource = interaction,
                    textStyle = PanelType.Option.copy(color = Color.White),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { hits.firstOrNull()?.let { search.openResult(it, nav) } }),
                    modifier = Modifier.fillMaxWidth().focusRequester(field).testTag("settings-search-field"),
                )
            }
        }
        when {
            shown.isNotEmpty() -> {
                if (search.query.isBlank()) Label(SearchCopy.recent.text(), PanelType.Section, Palette.Secondary, Modifier.padding(start = PanelMetrics.RowPad, top = 10.dp))
                shown.forEach { entry ->
                    com.sokoul.pc.ui.PanelOption(
                        entry.label.text(),
                        Modifier.testTag("settings-result-${entry.rowId}"),
                        subtitle = entry.path(),
                        chevron = true,
                        nacre = true,
                        requester = requesters.getOrPut(entry.rowId) { FocusRequester() },
                        onClick = { search.openResult(entry, nav) },
                    )
                }
            }
            search.query.isBlank() -> Label(SearchCopy.empty.text(), PanelType.Callout, Palette.Secondary, Modifier.padding(start = PanelMetrics.RowPad, top = 10.dp, end = 30.dp))
            else -> Label(SearchCopy.none(search.query.trim()).text(), PanelType.Callout, Palette.Secondary, Modifier.padding(start = PanelMetrics.RowPad, top = 10.dp, end = 30.dp).testTag("settings-search-none"))
        }
    }
    // Back from a result lands on that result (remote, keyboard); a touch tablet keeps nothing lit.
    LaunchedEffect(Unit) {
        delay(60)
        val again = back?.let { requesters[it.rowId] }
        search.returnTo = null
        if (again != null && !com.sokoul.pc.ui.Form.tablet) runCatching { again.requestFocus() }
    }
    // OK on "Rechercher" goes to the field (and its keyboard); passing over the row with the remote does not.
    LaunchedEffect(search.typing) {
        if (!search.typing) return@LaunchedEffect
        delay(60)
        runCatching { field.requestFocus() }
        search.typing = false
    }
}
