package com.sokoul.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.File

/** The API the server speaks, sent on every answer in [API_HEADER] (openspec/changes/resilience). */
const val API_VERSION = 1
/** Clients sending an older [API_HEADER] get `426 client_too_old`; a client without the header is served. */
const val MIN_CLIENT_API = 1
const val API_HEADER = "Sokoul-Api"

@Serializable data class HealthBody(val status: String, val version: String, val api: Int = API_VERSION)
@Serializable data class HealthPart(val name: String, val ok: Boolean, val detail: String? = null)
@Serializable data class HealthDetail(
    val status: String,
    val version: String,
    val api: Int,
    val uptimeSeconds: Long,
    val parts: List<HealthPart>,
    /** Sources resting after failures in a row (provider ids only). */
    val openCircuits: List<String>,
)

/**
 * What `/health` (status only, public) and the owner's `GET /api/health` (each part) report. Nothing here returns a
 * key, a path or a member's data: free space is in whole GiB, the vault is "present" or not.
 */
class Health(
    private val db: Database,
    private val vaultKeyFile: File,
    private val openCircuits: () -> List<String>,
    private val nowMillis: () -> Long,
    private val minFreeBytes: Long = 1L shl 30,
    /** Tests replace it to play a database that no longer answers. */
    private val probe: () -> Boolean = { db.query("SELECT 1") { it.getInt(1) } == listOf(1) },
) {
    private val startedAt = nowMillis()

    /** `SELECT 1` within two seconds. */
    suspend fun databaseOk(): Boolean = withTimeoutOrNull(2_000) {
        withContext(Dispatchers.IO) { runCatching { probe() }.getOrDefault(false) }
    } ?: false

    suspend fun summary(): Pair<Boolean, HealthBody> {
        val ok = databaseOk()
        return ok to HealthBody(if (ok) "ok" else "degraded", SERVER_VERSION)
    }

    suspend fun detail(): HealthDetail {
        val database = databaseOk()
        // Only whether the file is there: opening the vault here could create a new key.
        val vault = runCatching { vaultKeyFile.isFile }.getOrDefault(false)
        val free = runCatching { db.file.absoluteFile.parentFile.usableSpace }.getOrDefault(0L)
        val disk = free >= minFreeBytes
        val parts = listOf(
            HealthPart("database", database),
            HealthPart("vault", vault, if (vault) null else "key_missing"),
            HealthPart("disk", disk, "${free shr 30} GiB free"),
        )
        return HealthDetail(
            status = if (parts.all { it.ok }) "ok" else "degraded",
            version = SERVER_VERSION,
            api = API_VERSION,
            uptimeSeconds = (nowMillis() - startedAt) / 1000,
            parts = parts,
            openCircuits = openCircuits().sorted(),
        )
    }
}
