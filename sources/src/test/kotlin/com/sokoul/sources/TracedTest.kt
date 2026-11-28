package com.sokoul.sources

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A source's search never throws to the player and never floods it. */
class TracedTest {
    @Test fun a_parser_that_throws_is_a_search_that_found_nothing() = runTest {
        assertTrue(traced { error("page changed shape") } is SourceResult.NotFound)
    }

    @Test fun a_throw_after_a_refused_page_keeps_the_reason() = runTest {
        val result = traced { siteTrace()?.note(SourceResult.BLOCKED); throw IllegalStateException() }
        assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
    }

    @Test fun links_are_deduplicated_and_capped() = runTest {
        val links = (0 until 100).map { SourceLink("S", "h", "https://h.test/${it % 60}", null, null, LinkFormat.Embed) }
        val found = traced { links } as SourceResult.Found
        assertEquals(MAX_LINKS, found.links.size)
        assertEquals(found.links.map { it.url }.distinct(), found.links.map { it.url })
    }
}
