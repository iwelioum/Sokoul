package com.sokoul.pc.library.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.sokoul.pc.data.L
import com.sokoul.pc.theme.PanelType
import com.sokoul.pc.ui.Label

/** Moves [item] one place up ([by] = -1) or down (+1); unchanged at either end. */
fun <T> List<T>.movedBy(item: T, by: Int): List<T> {
    val from = indexOf(item)
    val to = from + by
    if (from < 0 || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * An order the person sets (openspec settings-redesign, D4 reorderable list): one row per item with its rank.
 * - Remote and keyboard: OK picks the item up, Up and Down move it (the focus follows it), OK or Back puts it down.
 * - Touch: a tap picks it up; arrows on the row move it; a second tap puts it down.
 * Every move is saved at once through [onChange]. Row tags are `"$tag-<rank>"`, the rank counted from 0.
 * With [onRemove], a lifted item can also be taken out (Right on the remote, the cross on touch) while [canRemove] says so.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T : Any> ReorderList(
    items: List<T>, tag: String, name: (T) -> String,
    onRemove: ((T) -> Unit)? = null, canRemove: () -> Boolean = { true },
    onChange: (List<T>) -> Unit,
) {
    var order by remember(items) { mutableStateOf(items) }
    var moving by remember { mutableStateOf<T?>(null) }
    val removable = onRemove != null && canRemove()
    // After a removal the focus goes to the item now in its place (remote and keyboard; touch lights nothing).
    val requesters = remember { mutableMapOf<T, FocusRequester>() }
    var refocusAt by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(items, refocusAt) {
        val at = refocusAt ?: return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        order.getOrNull(at.coerceAtMost(order.lastIndex))?.let { runCatching { requesters[it]?.requestFocus() } }
        refocusAt = null
    }
    // Said for the hands in use: the remote's keys, or the arrows and a tap on a touch tablet.
    val hint = when {
        com.sokoul.pc.ui.Form.tablet && removable -> L("Arrows to move, cross to remove · tap to put down", "Flèches pour déplacer, croix pour retirer · touchez pour poser")
        com.sokoul.pc.ui.Form.tablet -> L("Arrows to move · tap to put down", "Flèches pour déplacer · touchez pour poser")
        removable -> L("Up and down to move · Right to remove · OK to put down", "Haut et bas pour déplacer · Droite pour retirer · OK pour poser")
        else -> L("Up and down to move · OK to put down", "Haut et bas pour déplacer · OK pour poser")
    }.text()
    order.forEachIndexed { index, item ->
        key(item) {
            val requester = remember { FocusRequester() }.also { requesters[item] = it }
            val bring = remember { BringIntoViewRequester() }
            val lifted = moving == item
            fun move(by: Int) {
                val next = order.movedBy(item, by)
                if (next != order) { order = next; onChange(next) }
            }
            fun remove() {
                if (!removable) return
                moving = null
                if (!com.sokoul.pc.ui.Form.tablet) refocusAt = index
                requesters.remove(item)
                onRemove?.invoke(item)
            }
            LaunchedEffect(index, lifted) { if (lifted) runCatching { bring.bringIntoView() } }
            val rowTag = "$tag-$index"
            com.sokoul.pc.ui.PanelOption(
                name(item),
                Modifier.testTag(rowTag).settingsTarget(rowTag, requester).bringIntoViewRequester(bring)
                    .semantics { stateDescription = "${index + 1} / ${order.size}" }
                    .onPreviewKeyEvent { e ->
                        if (!lifted) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionUp -> { if (e.type == KeyEventType.KeyDown) move(-1); true }
                            Key.DirectionDown -> { if (e.type == KeyEventType.KeyDown) move(1); true }
                            Key.DirectionRight -> { if (e.type == KeyEventType.KeyDown) remove(); true }
                            Key.DirectionLeft -> true
                            Key.Back, Key.Escape -> { if (e.type == KeyEventType.KeyUp) moving = null; true }
                            else -> false
                        }
                    },
                subtitle = if (lifted) hint else null,
                requester = requester,
                nacre = true,
                restFill = if (lifted) Color(0x33FFFFFF) else com.sokoul.pc.library.settingsRowRest(),
                leading = { ink -> Label("${index + 1}", PanelType.Option, ink.copy(alpha = 0.6f), maxLines = 1) },
                trailing = { ink, _ ->
                    if (!lifted) Icon(Icons.Filled.SwapVert, null, Modifier.size(28.dp), tint = ink.copy(alpha = 0.5f))
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Arrow(Icons.Filled.KeyboardArrowUp, ink, "$rowTag-up", index > 0) { move(-1) }
                        Arrow(Icons.Filled.KeyboardArrowDown, ink, "$rowTag-down", index < order.lastIndex) { move(1) }
                        if (onRemove != null) Arrow(Icons.Filled.Close, ink, "$rowTag-remove", removable) { remove() }
                    }
                },
                onClick = { moving = if (lifted) null else item },
            )
        }
    }
}

@Composable
private fun Arrow(icon: androidx.compose.ui.graphics.vector.ImageVector, ink: Color, tag: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(ink.copy(alpha = if (enabled) 0.12f else 0.04f))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(30.dp), tint = ink.copy(alpha = if (enabled) 1f else 0.3f)) }
}
