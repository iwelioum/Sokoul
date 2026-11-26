package com.sokoul.pc.account

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `GET /api/providers/allowed`: each gated source by id, and the rule for one the server does not know. */
@Serializable
data class AllowedSources(val sources: Map<String, Boolean> = emptyMap(), val unknownAllowed: Boolean = false)

/**
 * Which web sites this device may ask, as the owner of the Sokoul server decided (openspec/changes/provider-policy).
 *
 * Signed in to an account, the app follows the server's answer. It is read again after [maxAgeMillis], and kept when
 * the server cannot be reached. Before the first answer, the owner keeps every site and a member none. Signed out,
 * the app is the owner's own standalone install and nothing changes. This is a rule the apps keep, not a lock: a
 * device can always reach a public site by itself.
 */
class SourceAccess(
    private val account: SokoulAccount,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMillis: Long = 5 * 60_000L,
) {
    @Volatile private var known: AllowedSources? = null
    @Volatile private var knownFor: String? = null
    @Volatile private var readAt = 0L
    @Volatile private var triedAt = Long.MIN_VALUE / 2

    /** True when this device may ask [sourceName] (`Coflix`, `AnimeSama`…). */
    suspend fun allows(sourceName: String): Boolean {
        val session = account.session() ?: return true
        refreshIfStale(session.sessionId)
        val answer = known?.takeIf { knownFor == session.sessionId } ?: return session.user?.owner == true
        return answer.sources[idOf(sourceName)] ?: answer.unknownAllowed
    }

    private suspend fun refreshIfStale(sessionId: String) {
        if (knownFor == sessionId && clock() - readAt < maxAgeMillis) return
        // An unreachable server is asked again only every 30 s, so a search never waits on it source after source.
        if (clock() - triedAt < RETRY_MILLIS) return
        triedAt = clock()
        val body = (withTimeoutOrNull(3_000) { account.getWithSession(PATH, sessionId) } as? AccountResult.Ok<*>)?.value as? String ?: return
        val parsed = runCatching { json.decodeFromString(AllowedSources.serializer(), body) }.getOrNull() ?: return
        known = parsed
        knownFor = sessionId
        readAt = clock()
    }

    companion object {
        const val PATH = "/api/providers/allowed"
        private const val RETRY_MILLIS = 30_000L
        private val json = Json { ignoreUnknownKeys = true }

        /** The server's id of a source: its display name, lower-cased, letters and digits only. */
        fun idOf(sourceName: String): String = sourceName.lowercase().filter { it.isLetterOrDigit() }
    }
}
