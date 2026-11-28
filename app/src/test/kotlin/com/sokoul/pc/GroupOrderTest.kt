package com.sokoul.pc

import com.sokoul.pc.live.GroupOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupOrderTest {
    private val provider = listOf("AR| MBC", "DE| SPORT", "FR| CINEMA", "UK| NEWS", "4K-FR| UHD", "France Sport", "Kids", "VF Films")

    @Test fun the_groups_of_my_language_come_first_in_their_order() {
        assertEquals(listOf("FR| CINEMA", "4K-FR| UHD", "France Sport", "VF Films", "AR| MBC", "DE| SPORT", "UK| NEWS", "Kids"),
            GroupOrder.languageFirst(provider, "fr") { it })
    }

    @Test fun another_interface_language_brings_its_own_groups() {
        assertEquals(listOf("UK| NEWS", "AR| MBC", "DE| SPORT", "FR| CINEMA", "4K-FR| UHD", "France Sport", "Kids", "VF Films"),
            GroupOrder.languageFirst(provider, "en") { it })
        assertEquals("DE| SPORT", GroupOrder.languageFirst(provider, "de") { it }.first())
    }

    @Test fun a_language_without_groups_keeps_the_order() {
        assertEquals(provider, GroupOrder.languageFirst(provider, "ja") { it })
    }

    @Test fun the_language_is_read_from_the_prefix_then_the_words() {
        assertEquals("FR", GroupOrder.languageOf("BE| RTBF"))
        assertEquals("FR", GroupOrder.languageOf("Chaînes France"))
        assertEquals("EN", GroupOrder.languageOf("US: Sports"))
        assertNull(GroupOrder.languageOf("Kids"))
        // A word inside another is not a language: "Frisson", "Entertainment".
        assertNull(GroupOrder.languageOf("Frisson Entertainment"))
    }
}
