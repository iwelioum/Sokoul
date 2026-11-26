package com.sokoul.server

import com.sokoul.credentials.ServiceCheck
import kotlinx.serialization.Serializable
import org.sqlite.SQLiteConfig
import java.io.File

/** One service's outcome of an import: `stored`, `kept` (already set), `missing` (none in the app), or a refusal code. */
@Serializable data class PcImportEntry(val service: String, val result: String)

@Serializable data class PcImportBody(val found: Boolean, val entries: List<PcImportEntry>)

/**
 * Copies the keys the Sokoul PC app saved on this computer (`%APPDATA%\SokoulPC\sokoul.db`, settings `api_key_<id>`,
 * and its first IPTV playlist) into one account's vault. Each value goes through [Vault.put], so it is checked with
 * its service first and never replaces a key the account already has. Values are read here and never returned.
 */
class PcKeyImport(private val vault: Vault, private val appDb: () -> File? = ::defaultAppDb) {

    suspend fun run(userId: String): PcImportBody {
        val file = appDb()?.takeIf { it.isFile } ?: return PcImportBody(found = false, entries = emptyList())
        val values = read(file)
        val entries = Vault.SERVICES.sorted().map { service ->
            val value = values[service]
            val result = when {
                value.isNullOrBlank() -> "missing"
                else -> when (val r = vault.put(userId, service, value, onlyIfAbsent = true)) {
                    is Vault.PutResult.Stored -> "stored"
                    is Vault.PutResult.Rejected -> if (r.code == "already_configured") "kept" else r.code
                }
            }
            PcImportEntry(service, result)
        }
        return PcImportBody(found = true, entries = entries)
    }

    private fun read(file: File): Map<String, String> {
        val config = SQLiteConfig().apply { setReadOnly(true); setBusyTimeout(5_000) }
        return config.createConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            val out = HashMap<String, String>()
            c.prepareStatement("SELECT key, value FROM settings WHERE key LIKE 'api_key_%'").use { st ->
                st.executeQuery().use { rs ->
                    while (rs.next()) {
                        val service = rs.getString(1).removePrefix("api_key_")
                        if (service in Vault.SERVICES) rs.getString(2)?.trim()?.takeIf { it.isNotEmpty() }?.let { out[service] = it }
                    }
                }
            }
            runCatching {
                c.prepareStatement("SELECT type, url, username, password FROM playlists ORDER BY id LIMIT 1").use { st ->
                    st.executeQuery().use { rs ->
                        if (rs.next()) {
                            val url = rs.getString(2)?.trim().orEmpty()
                            val user = rs.getString(3)?.trim().orEmpty()
                            val pass = rs.getString(4).orEmpty()
                            val iptv = if (user.isNotEmpty() && pass.isNotEmpty()) ServiceCheck.xtreamValue(url, user, pass) else url
                            if (iptv.isNotBlank()) out[ServiceCheck.IPTV] = iptv
                        }
                    }
                }
            }
            out
        }
    }

    override fun toString(): String = "PcKeyImport(***)"

    companion object {
        /** Where the PC app keeps its data: `-Dsokoul.data`, else `%APPDATA%\SokoulPC` (as `AppDirs.data`). */
        fun defaultAppDb(): File? {
            val dir = System.getProperty("sokoul.data")?.let(::File)
                ?: System.getenv("APPDATA")?.let { File(it, "SokoulPC") }
                ?: File(System.getProperty("user.home"), ".sokoul/SokoulPC")
            return File(dir, "sokoul.db")
        }
    }
}
