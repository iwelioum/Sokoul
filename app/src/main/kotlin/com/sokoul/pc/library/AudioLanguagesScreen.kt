package com.sokoul.pc.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.sokoul.desktop.data.AudioIntent
import com.sokoul.pc.data.L
import com.sokoul.pc.theme.Metrics
import com.sokoul.pc.theme.Palette
import com.sokoul.pc.theme.Type
import com.sokoul.pc.ui.Label
import com.sokoul.pc.ui.tvFocusable

/** The languages offered to add, besides the work's original one; any other comes from the tools or a later list. */
internal val AUDIO_LANGUAGE_CHOICES = listOf("fr", "en", "es", "it", "de", "pt", "ja", "ko", "zh", "ru", "ar", "hi", "tr", "nl", "pl", "sv")

/** "Original audio", or the language's name in the interface language. */
internal fun audioEntryName(entry: String): String =
    if (entry == AudioIntent.ORIGINAL) L("Original audio", "Audio original").text() else com.sokoul.pc.playback.ui.languageName(entry)

/** "French → Original audio": the wanted languages in order, as one line. */
// The arrow points the way the text reads: right to left in Arabic.
internal fun audioIntentSummary(intent: AudioIntent): String =
    intent.languages.joinToString(if (com.sokoul.pc.i18n.InterfaceLanguages.current().rtl) " ← " else " → ", transform = ::audioEntryName)

/** A language as a row: OK runs [onClick]; [trailing] shows what it does when it does something. */
@Composable
internal fun LanguageRow(name: String, trailing: ImageVector?, requester: FocusRequester, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fill by animateColorAsState(if (focused) Palette.FocusFill else Palette.RowFill)
    val text = if (focused) Palette.OnFocus else Palette.OnBackground
    Row(
        modifier.height(Metrics.RowHeight).clip(RoundedCornerShape(50)).background(fill)
            .tvFocusable(onFocusChanged = { focused = it }, onClick = onClick, requester = requester).padding(horizontal = 30.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(name, Type.Button.copy(fontSize = Type.Button.fontSize * 0.96f), text, Modifier.weight(1f), maxLines = 1)
        trailing?.let { Icon(it, null, tint = if (focused) Palette.OnFocus else Palette.Secondary, modifier = Modifier.size(32.dp)) }
    }
}
