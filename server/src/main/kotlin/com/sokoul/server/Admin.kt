package com.sokoul.server

import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** openspec/changes/control-centre: what the owner's page shows and the switches it turns. */
@Serializable data class AdminAlert(val id: String, val level: String, val days: Long? = null, val count: Int? = null)
@Serializable data class AdminMembers(val total: Int, val devices: Int, val invites: Int)
/** One app version in use and how many signed-in devices last used it. */
@Serializable data class AdminClient(val client: String, val devices: Int)
@Serializable data class AdminBackups(val count: Int, val newestAt: Long? = null)
@Serializable data class AdminDomain(val renewBy: String? = null, val daysLeft: Long? = null)
@Serializable data class AdminLogEntry(val at: Long, val action: String, val target: String? = null)
/** One outside service: who may use it, whether it rests after failures, its calls and failures in the last 24 h
 *  (null where the server cannot count them). */
@Serializable data class AdminProvider(
    val id: String, val name: String, val kind: String, val rights: String, val access: String, val resting: Boolean,
    val calls: Int? = null, val failures: Int? = null,
)
@Serializable data class AdminOverview(
    val health: HealthDetail,
    /** True when the owner opened the page through Cloudflare: cutting remote access then cuts this page too. */
    val viaTunnel: Boolean = false,
    val alerts: List<AdminAlert>,
    val members: AdminMembers,
    val backups: AdminBackups,
    val domain: AdminDomain,
    val remoteOff: Boolean,
    val log: List<AdminLogEntry>,
    val providers: List<AdminProvider> = emptyList(),
    val clients: List<AdminClient> = emptyList(),
)
@Serializable data class DomainRequest(val renewBy: String? = null)
@Serializable data class RemoteRequest(val off: Boolean)
@Serializable data class RevokeAllBody(val revoked: Int)

/** The owner's actions on the instance: when and what, with an id; never an e-mail, a key or viewing history. */
class AdminLog(private val db: Database, private val nowMillis: () -> Long, private val keep: Int = 500) {
    fun record(actor: String, action: String, target: String? = null) {
        db.writeTransaction { c ->
            c.update("INSERT INTO admin_log (at, actor, action, target) VALUES (?, ?, ?, ?)", nowMillis(), actor, action, target)
            c.update("DELETE FROM admin_log WHERE id NOT IN (SELECT id FROM admin_log ORDER BY id DESC LIMIT ?)", keep)
        }
    }

    fun newest(limit: Int = 50): List<AdminLogEntry> =
        db.query("SELECT at, action, target FROM admin_log ORDER BY id DESC LIMIT ?", limit) { rs ->
            AdminLogEntry(rs.getLong(1), rs.getString(2), rs.getString(3))
        }
}

/**
 * The emergency cut of remote access: while on, every request arriving through Cloudflare gets 503 `remote_off`.
 * Kept in memory (read on every request), stored in `instance_settings` so it survives a restart.
 */
class Emergency(private val db: Database) {
    @Volatile var remoteOff: Boolean =
        db.query("SELECT value FROM instance_settings WHERE name = 'remote_off'") { it.getString(1) }.singleOrNull() == "true"
        private set

    @Synchronized
    fun setRemoteOff(off: Boolean) {
        db.update(
            "INSERT INTO instance_settings (name, value) VALUES ('remote_off', ?) ON CONFLICT(name) DO UPDATE SET value = excluded.value",
            off.toString(),
        )
        remoteOff = off
    }
}

class Admin(
    private val db: Database,
    private val accounts: Accounts,
    private val limiter: FailureLimiter,
    private val log: AdminLog,
    private val emergency: Emergency,
    private val nowMillis: () -> Long,
    private val backupsDir: File = File(db.file.absoluteFile.parentFile, "backups"),
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val providers: ProviderPolicy? = null,
    private val usage: ProviderUsage? = null,
) {
    /** Every provider of the registry with its state; resting names come from the health check. */
    fun providers(resting: List<String>): List<AdminProvider> {
        val policy = providers ?: return emptyList()
        val restingIds = resting.map(Providers::idOf).toSet()
        return Providers.ALL.map { p ->
            val counted = usage?.takeIf { p.id !in Providers.UNCOUNTED }?.lastDay(p.id)
            AdminProvider(p.id, p.name, p.kind, p.rights.wire, policy.access(p.id).wire, p.id in restingIds, counted?.first, counted?.second)
        }
    }

    fun domainRenewBy(): LocalDate? =
        db.query("SELECT value FROM instance_settings WHERE name = 'domain_renew_by'") { it.getString(1) }.singleOrNull()
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** A date like 2027-11-26, or null to forget it. */
    fun setDomainRenewBy(actor: String, value: String?) {
        val date = value?.trim()?.takeIf { it.isNotEmpty() }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull() ?: throw ApiError(400, "invalid_date")
        }
        if (date == null) db.update("DELETE FROM instance_settings WHERE name = 'domain_renew_by'")
        else db.update(
            "INSERT INTO instance_settings (name, value) VALUES ('domain_renew_by', ?) ON CONFLICT(name) DO UPDATE SET value = excluded.value",
            date.toString(),
        )
        log.record(actor, "domain_date", date?.toString())
    }

    fun setRemoteOff(actor: String, off: Boolean) {
        emergency.setRemoteOff(off)
        log.record(actor, if (off) "remote_off" else "remote_on")
    }

    /** Signs out every device of every account but [keepSession]; returns the revoked session ids. */
    fun revokeAll(actor: String, keepSession: String): Set<String> {
        val ids = db.writeTransaction { c ->
            val ids = c.query("SELECT id FROM sessions WHERE revoked_at IS NULL AND id <> ?", keepSession) { it.getString(1) }.toSet()
            c.update("UPDATE sessions SET revoked_at = ? WHERE revoked_at IS NULL AND id <> ?", nowMillis(), keepSession)
            // A TV confirmed a moment ago but not yet polled would otherwise get a session after the revoke.
            c.update("UPDATE device_links SET consumed_at = ? WHERE consumed_at IS NULL", nowMillis())
            ids
        }
        log.record(actor, "revoke_all", ids.size.toString())
        return ids
    }

    /** When a backup was made: from its name (`sokoul-server-yyyyMMdd-HHmmss.db`, as tools/server.ps1 writes it),
     *  since a plain copy keeps the database's own write time; otherwise the file's time. */
    private fun backupTime(file: File): Long =
        Regex("(\\d{8}-\\d{6})\\.(db|sokbak)$").find(file.name)?.groupValues?.get(1)
            ?.let { runCatching { LocalDateTime.parse(it, BACKUP_NAME).atZone(zone).toInstant().toEpochMilli() }.getOrNull() }
            ?: file.lastModified()

    fun overview(health: HealthDetail, viaTunnel: Boolean = false): AdminOverview {
        val today = Instant.ofEpochMilli(nowMillis()).atZone(zone).toLocalDate()
        val members = accounts.members()
        val invites = db.query("SELECT COUNT(*) FROM invites WHERE used_at IS NULL AND expires_at > ?", nowMillis()) { it.getInt(1) }.single()
        // Hand-made copies (`server.ps1 backup`) and the server's own sealed ones (updates-and-recovery).
        val files = backupsDir.listFiles { f -> f.isFile && !f.name.startsWith(".") && (f.name.endsWith(".db") || f.name.endsWith(Backups.EXTENSION)) }.orEmpty()
        val newest = files.maxOfOrNull { backupTime(it) }
        val renewBy = domainRenewBy()
        val daysLeft = renewBy?.let { ChronoUnit.DAYS.between(today, it) }
        val locked = limiter.blockedCount("account:")
        val providerList = providers(health.openCircuits)
        // Failing: at least 5 failures in a day, and half the calls or more.
        val failing = providerList.count { (it.failures ?: 0) >= 5 && (it.failures ?: 0) * 2 >= (it.calls ?: 0) }
        val alerts = buildList {
            if (daysLeft != null && daysLeft < 0) add(AdminAlert("domain_expired", "critical", -daysLeft))
            else if (daysLeft != null && daysLeft <= 30) add(AdminAlert("domain_soon", "warning", daysLeft))
            if (health.parts.any { it.name == "vault" && !it.ok }) add(AdminAlert("vault_missing", "critical"))
            if (health.parts.any { it.name == "disk" && !it.ok }) add(AdminAlert("disk_low", "warning"))
            if (newest == null || nowMillis() - newest > 7 * 24 * 3600_000L) add(AdminAlert("no_recent_backup", "warning"))
            if (locked > 0) add(AdminAlert("logins_locked", "warning", count = locked))
            if (failing > 0) add(AdminAlert("providers_failing", "warning", count = failing))
        }
        return AdminOverview(
            health = health,
            viaTunnel = viaTunnel,
            alerts = alerts,
            members = AdminMembers(members.size, members.sumOf { it.deviceCount }, invites),
            backups = AdminBackups(files.size, newest),
            domain = AdminDomain(renewBy?.toString(), daysLeft),
            remoteOff = emergency.remoteOff,
            log = log.newest(),
            providers = providerList,
            clients = db.query(
                "SELECT COALESCE(client, ''), COUNT(*) FROM sessions WHERE revoked_at IS NULL AND expires_at > ? " +
                    "GROUP BY COALESCE(client, '') ORDER BY COUNT(*) DESC, 1",
                nowMillis(),
            ) { AdminClient(it.getString(1), it.getInt(2)) },
        )
    }

    private companion object {
        val BACKUP_NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}
