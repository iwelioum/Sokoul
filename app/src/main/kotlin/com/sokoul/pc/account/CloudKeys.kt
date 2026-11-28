package com.sokoul.pc.account

import com.sokoul.desktop.data.DesktopDb
import com.sokoul.desktop.data.ProviderConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/** `GET /api/keys` of the account cloud: each service's key, for this user's own device only. */
@Serializable
private data class CloudKeysBody(val keys: Map<String, CloudKey> = emptyMap())

@Serializable
private data class CloudKey(val value: String, val updatedAt: Long = 0) {
    override fun toString(): String = "CloudKey(value=***)"
}

@Serializable
private data class PutKey(val value: String) {
    override fun toString(): String = "PutKey(value=***)"
}

/**
 * Keys follow the account (openspec/changes/cloud-accounts, owner decision 2026-11-26): a key typed on one device
 * reaches the user's other signed-in devices, a key removed on one is removed everywhere.
 *
 * Only keys typed on the device travel, never the keys built into the app. To tell "changed here" from "changed
 * elsewhere", the device keeps the SHA-256 of the value it last agreed on with the account (setting
 * `cloud_key_seen_<service>`), never the value a second time. Runs after each sync cycle; failures wait for the next.
 */
class CloudKeys(private val account: SokoulAccount, private val db: DesktopDb) {
    /** Number of keys changed on this device or in the account; null when the account could not be reached. */
    suspend fun sync(): Int? {
        val remote = when (val r = account.getWithSession(PATH)) {
            is AccountResult.Ok -> runCatching { json.decodeFromString<CloudKeysBody>(r.value).keys }.getOrNull() ?: return null
            // A PC server answers 404 here: it keeps keys in its own vault (AccountVault).
            is AccountResult.Failed -> return null
        }
        var changed = 0
        for (service in SERVICES) {
            val local = ProviderConfig.enteredKey(db, service)
            val cloud = remote[service]?.value
            val seen = db.setting(seenKey(service))
            when {
                local == cloud -> remember(service, local)
                local == null -> if (seen != null && seen == digest(cloud!!)) {
                    // Removed on this device since the last agreement: remove it from the account.
                    if (account.deleteWithSession("$PATH/$service") is AccountResult.Ok) { remember(service, null); changed++ }
                } else {
                    ProviderConfig.setKey(db, service, cloud); remember(service, cloud); changed++
                }
                cloud == null -> if (seen != null && seen == digest(local)) {
                    // Removed on another device.
                    ProviderConfig.setKey(db, service, null); remember(service, null); changed++
                } else if (put(service, local)) {
                    remember(service, local); changed++
                }
                // Both set and different: the side that moved since the last agreement wins.
                seen != null && seen == digest(local) -> { ProviderConfig.setKey(db, service, cloud); remember(service, cloud); changed++ }
                else -> if (put(service, local)) { remember(service, local); changed++ }
            }
        }
        return changed
    }

    private suspend fun put(service: String, value: String): Boolean =
        account.putWithSession("$PATH/$service", json.encodeToString(PutKey.serializer(), PutKey(value))) is AccountResult.Ok

    private fun remember(service: String, value: String?) = db.putSetting(seenKey(service), value?.let(::digest))

    companion object {
        const val PATH = "/api/keys"

        /** The account cloud's services that the apps keep as typed keys (IPTV has its own screen). */
        val SERVICES = listOf("tmdb", "realdebrid", "omdb", "fanart", "tvdb", "watchmode", "tastedive", "motn", "opensubtitles", "subdl",
            "footballdata", "apifootball", "scorebat")

        private val json = Json { ignoreUnknownKeys = true }
        private fun seenKey(service: String) = "cloud_key_seen_$service"

        internal fun digest(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
