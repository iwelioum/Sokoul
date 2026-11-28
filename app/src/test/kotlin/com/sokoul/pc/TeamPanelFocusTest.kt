package com.sokoul.pc

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.runComposeUiTest
import com.sokoul.iptv.data.net.SportLeague
import com.sokoul.iptv.data.sport.TeamSheets
import com.sokoul.pc.live.sport.TeamPanel
import com.sokoul.pc.live.sport.TeamRef
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

class TeamPanelFocusTest {
    /** Answers without a network: a roster of one player for every address. */
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body("""{"athletes":[{"displayName":"Diego Conde","jersey":"13"}]}""".toResponseBody()).build()
    }.build()

    @OptIn(ExperimentalTestApi::class)
    @Test fun the_focus_stays_in_the_panel_once_the_team_has_loaded() = runComposeUiTest {
        setContent { TeamPanel(TeamRef(SportLeague.LaLiga, "244", "Betis"), TeamSheets(http), spoilerFree = false, onClose = {}) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() && onAllNodes(androidx.compose.ui.test.hasText("Diego Conde")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        onAllNodes(isFocused()).fetchSemanticsNodes().let { org.junit.Assert.assertEquals(1, it.size) }
    }
}
