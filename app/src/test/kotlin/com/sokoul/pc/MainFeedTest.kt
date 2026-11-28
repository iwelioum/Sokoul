package com.sokoul.pc

import com.sokoul.pc.live.sport.mainFeed
import org.junit.Assert.assertEquals
import org.junit.Test

class MainFeedTest {
    @Test fun backup_feeds_count_as_one_channel() {
        val names = listOf("BEIN SPORTS 05", "BEIN SPORTS 05 [BK]", "Bein Sports 05 (BK1)", "BEIN-SPORTS 05 (Tod)")
        assertEquals(listOf("BEIN SPORTS 05", "BEIN-SPORTS 05 (TOD)"), names.map(::mainFeed).distinct())
    }
}
