package com.sokoul.server

import kotlinx.serialization.Serializable

@Serializable data class LoanBody(
    val service: String,
    val lenderId: String, val lenderName: String,
    val borrowerId: String, val borrowerName: String,
    val createdAt: Long,
)

@Serializable data class LoansBody(
    /** Keys the caller lends. */
    val given: List<LoanBody>,
    /** Keys lent to the caller. */
    val received: List<LoanBody>,
    /** Every loan on the instance; only for the owner, empty otherwise. */
    val all: List<LoanBody>,
    val membersMayLend: Boolean,
    val mayLend: Boolean,
)

@Serializable data class LoanRequest(val borrowerId: String, val service: String)
@Serializable data class LendingSetting(val enabled: Boolean)
@Serializable data class AccountName(val id: String, val name: String)

/**
 * Keys lent from one account to another (openspec/changes/onboarding-and-key-loans). The value never leaves the
 * server: [resolve] hands the lender's key to server code only, and only while the borrower has none of their own.
 * The lender or the owner takes a loan back at any time; nothing is lent by default.
 */
class KeyLoans(private val db: Database, private val vault: Vault, private val nowMillis: () -> Long) {
    companion object {
        /** Accounts bound to one public IP at a time (Real-Debrid): sharing them gets the lender banned. */
        val NOT_LENDABLE = setOf("realdebrid")
    }

    fun membersMayLend(): Boolean =
        db.query("SELECT value FROM instance_settings WHERE name = 'members_may_lend'") { it.getString(1) }.singleOrNull() == "true"

    /** Turning it off ends every loan a member made. */
    fun setMembersMayLend(enabled: Boolean) = db.writeTransaction { c ->
        c.update(
            "INSERT INTO instance_settings (name, value) VALUES ('members_may_lend', ?) " +
                "ON CONFLICT(name) DO UPDATE SET value = excluded.value",
            enabled.toString(),
        )
        if (!enabled) c.update("DELETE FROM key_loans WHERE lender_id IN (SELECT id FROM users WHERE role = 'member')")
    }

    fun mayLend(role: Role): Boolean = role == Role.OWNER || membersMayLend()

    /** The user's own key, else a key lent to them whose lender may still lend it. */
    fun resolve(userId: String, service: String): String? {
        vault.reveal(userId, service)?.let { return it }
        // A loan made before Real-Debrid became unlendable is never used.
        if (service in NOT_LENDABLE) return null
        val (lenderId, role) = db.query(
            "SELECT l.lender_id, u.role FROM key_loans l JOIN users u ON u.id = l.lender_id WHERE l.borrower_id = ? AND l.service = ?",
            userId, service,
        ) { it.getString(1) to Role.of(it.getString(2)) }.singleOrNull() ?: return null
        if (!mayLend(role)) return null
        return vault.reveal(lenderId, service)
    }

    fun lend(lender: SessionPrincipal, borrowerId: String, service: String) {
        if (service !in Vault.SERVICES) throw ApiError(400, "unknown_service")
        // Real-Debrid allows one public IP at a time: a lent account used from two homes gets the lender banned.
        if (service in NOT_LENDABLE) throw ApiError(400, "not_lendable")
        if (!mayLend(lender.role)) throw ApiError(403, "lending_off")
        if (borrowerId == lender.userId) throw ApiError(400, "invalid_borrower")
        db.writeTransaction { c ->
            // Only a key of one's own: a borrowed key is never lent on.
            if (c.query("SELECT 1 FROM credentials WHERE user_id = ? AND service = ? AND verdict = 'accepted'", lender.userId, service) { 1 }.isEmpty()) {
                throw ApiError(409, "no_own_key")
            }
            if (c.query("SELECT 1 FROM users WHERE id = ? AND name IS NOT NULL", borrowerId) { 1 }.isEmpty()) {
                throw ApiError(404, "not_found")
            }
            val current = c.query("SELECT lender_id FROM key_loans WHERE borrower_id = ? AND service = ?", borrowerId, service) { it.getString(1) }
                .singleOrNull()
            if (current != null && current != lender.userId) throw ApiError(409, "already_lent")
            if (current == null) {
                c.update(
                    "INSERT INTO key_loans (borrower_id, service, lender_id, created_at) VALUES (?, ?, ?, ?)",
                    borrowerId, service, lender.userId, nowMillis(),
                )
            }
        }
    }

    /** The lender takes it back, or the owner ends anyone's loan. */
    fun takeBack(caller: SessionPrincipal, borrowerId: String, service: String): Boolean =
        if (caller.role == Role.OWNER) {
            db.update("DELETE FROM key_loans WHERE borrower_id = ? AND service = ?", borrowerId, service) == 1
        } else {
            db.update("DELETE FROM key_loans WHERE borrower_id = ? AND service = ? AND lender_id = ?", borrowerId, service, caller.userId) == 1
        }

    /** The lent key was deleted: its loans end with it. */
    fun endLoansOf(lenderId: String, service: String) {
        db.update("DELETE FROM key_loans WHERE lender_id = ? AND service = ?", lenderId, service)
    }

    fun overview(caller: SessionPrincipal): LoansBody {
        val all = db.query(
            "SELECT l.service, l.lender_id, lu.name, l.borrower_id, bu.name, l.created_at FROM key_loans l " +
                "JOIN users lu ON lu.id = l.lender_id JOIN users bu ON bu.id = l.borrower_id ORDER BY l.created_at, l.service",
        ) { LoanBody(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getLong(6)) }
        val membersMayLend = membersMayLend()
        return LoansBody(
            given = all.filter { it.lenderId == caller.userId },
            received = all.filter { it.borrowerId == caller.userId },
            all = if (caller.role == Role.OWNER) all else emptyList(),
            membersMayLend = membersMayLend,
            mayLend = caller.role == Role.OWNER || membersMayLend,
        )
    }

    /** The other accounts, to choose a borrower. Only for someone allowed to lend. */
    fun people(caller: SessionPrincipal): List<AccountName> {
        if (!mayLend(caller.role)) throw ApiError(403, "lending_off")
        return db.query("SELECT id, name FROM users WHERE id <> ? AND name IS NOT NULL ORDER BY name COLLATE NOCASE", caller.userId) {
            AccountName(it.getString(1), it.getString(2))
        }
    }
}
