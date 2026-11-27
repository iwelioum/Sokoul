package com.sokoul.pc

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import com.sokoul.pc.library.settings.ReorderList
import com.sokoul.pc.library.settings.movedBy
import org.junit.Assert.assertEquals
import org.junit.Test

/** Shared settings components (openspec settings-redesign, task 4.1): the reorderable list. */
class SettingsComponentsTest {
    @Test fun `moving an item swaps it with its neighbour and stops at either end`() {
        val list = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), list.movedBy("a", 1))
        assertEquals(listOf("a", "c", "b"), list.movedBy("c", -1))
        assertEquals(list, list.movedBy("a", -1))
        assertEquals(list, list.movedBy("c", 1))
        assertEquals(list, list.movedBy("z", 1))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun okPicksUpDownMovesTheFocusFollowsAndBackPutsDown() = runComposeUiTest {
        com.sokoul.pc.i18n.Strings.applyLanguage("fr")
        var saved by mutableStateOf(listOf("veev", "doodstream", "vidara"))
        setContent {
            com.sokoul.pc.ui.ScaledRoot { Column { ReorderList(saved, "hoster", { it }) { saved = it } } }
        }
        waitForIdle()
        onNodeWithTag("hoster-0").requestFocus()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithTag("hoster-0").assertTextContains("Haut et bas pour déplacer", substring = true)
        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        assertEquals(listOf("doodstream", "vidara", "veev"), saved)
        onNodeWithTag("hoster-2").assertTextContains("veev").assertIsFocused()
        // At the bottom, Down keeps the item there and the focus on it.
        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        assertEquals(listOf("doodstream", "vidara", "veev"), saved)
        onRoot().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        // Put down: Up moves the focus again, not the item.
        onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        waitForIdle()
        assertEquals(listOf("doodstream", "vidara", "veev"), saved)
        onNodeWithTag("hoster-1").assertIsFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun aTapPicksUpAndTheArrowsMove() = runComposeUiTest {
        var saved by mutableStateOf(listOf("a", "b", "c"))
        setContent {
            com.sokoul.pc.ui.ScaledRoot { Column { ReorderList(saved, "src", { it }) { saved = it } } }
        }
        waitForIdle()
        onNodeWithTag("src-2").performClick()
        waitForIdle()
        onNodeWithTag("src-2-up").performClick()
        waitForIdle()
        assertEquals(listOf("a", "c", "b"), saved)
    }
}
