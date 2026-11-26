package com.sokoul.pc

import com.sokoul.pc.account.AccountUser
import com.sokoul.pc.account.MemoryAccountStore
import com.sokoul.pc.account.Secret
import com.sokoul.pc.account.SokoulAccount
import com.sokoul.pc.account.SourceAccess
import com.sokoul.pc.account.StoredSession
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The apps follow the owner's choice of sites when signed in (openspec/changes/provider-policy). */
class SourceAccessTest {
    private val server = MockWebServer().apply { start() }
    private var now = 0L

    @After fun stop() = server.shutdown()

    private fun access(role: String?): SourceAccess {
        val store = MemoryAccountStore(server.url("/").toString().trimEnd('/'),
            role?.let { StoredSession(Secret("token"), "s1", AccountUser("u1", "Sam", it)) })
        return SourceAccess(SokoulAccount(store, OkHttpClient()), clock = { now })
    }

    @Test fun `signed out, the device keeps every site and asks nothing`() = runBlocking {
        assertTrue(access(null).allows("Coflix"))
        assertEquals(0, server.requestCount)
    }

    @Test fun `a member follows the server, and an unknown site follows its rule`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"sources":{"coflix":true,"purstream":false},"unknownAllowed":false}"""))
        val a = access("member")
        assertTrue(a.allows("Coflix"))
        assertFalse(a.allows("PurStream"))
        assertFalse(a.allows("Wiflix"))
        assertEquals("/api/providers/allowed", server.takeRequest().path)
        assertEquals(1, server.requestCount)
    }

    @Test fun `before any answer, a member gets no site and the owner keeps them all, without waiting on each source`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        val member = access("member")
        assertFalse(member.allows("Coflix"))
        assertFalse(member.allows("FStream"))
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(access("owner").allows("Coflix"))
    }

    @Test fun `the answer is read again after five minutes`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"sources":{"coflix":false},"unknownAllowed":false}"""))
        server.enqueue(MockResponse().setBody("""{"sources":{"coflix":true},"unknownAllowed":false}"""))
        val a = access("member")
        assertFalse(a.allows("Coflix"))
        now += 5 * 60_000L
        assertTrue(a.allows("Coflix"))
    }
}
