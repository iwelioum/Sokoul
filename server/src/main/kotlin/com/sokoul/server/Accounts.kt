package com.sokoul.server

import kotlinx.serialization.Serializable
import java.sql.Connection
import java.sql.SQLException

enum class Role(val wire: String) {
    OWNER("owner"), MEMBER("member");

    companion object {
        fun of(wire: String): Role = entries.first { it.wire == wire }
    }
}

data class User(val id: String, val name: String, val role: Role)

data class Invite(val id: String, val code: String, val expiresAt: Long)
@Serializable data class PendingInvite(val id: String, val email: String?, val expiresAt: Long)
@Serializable data class MemberSummary(
    val id: String, val name: String, val role: String, val createdAt: Long, val lastSeenAt: Long?, val deviceCount: Int,
)
internal data class PasswordProof(val user: User, val hash: ByteArray)

/**
 * People on this instance (Lot 4, task 5.1): one owner, created once at first start, and members who join with a
 * single-use invitation from the owner. Names are unique ignoring case. Passkeys come later.
 */
class Accounts(
    private val db: Database,
    private val hasher: PassphraseHasher,
    private val nowMillis: () -> Long,
) {
    fun hasUsers(): Boolean = db.query("SELECT EXISTS (SELECT 1 FROM users)") { it.getInt(1) == 1 }.single()

    /** Creates the owner; refused with 409 `already_set_up` once anyone exists. */
    fun createOwner(name: String, passphrase: String): User {
        val cleanName = checkName(name)
        checkPassphrase(passphrase)
        if (hasUsers()) throw ApiError(409, "already_set_up")
        val hash = hasher.hash(passphrase)
        return try {
            db.transaction { c ->
                val count = c.query("SELECT COUNT(*) FROM users") { it.getInt(1) }.single()
                if (count > 0) throw ApiError(409, "already_set_up")
                insertUser(c, cleanName, Role.OWNER, hash)
            }
        } catch (e: SQLException) {
            // A concurrent setup won the race: the single-owner index refused this one.
            if (e.isUniqueViolation()) throw ApiError(409, "already_set_up") else throw e
        }
    }

    /** The user if [passphrase] matches; null otherwise (unknown name or wrong passphrase, indistinguishable). */
    internal fun verify(name: String, passphrase: String): PasswordProof? {
        if (passphrase.length > PassphraseHasher.MAX_LENGTH) return null
        val row = db.query(
            "SELECT id, name, role, passphrase_hash, passphrase_salt, passphrase_iterations FROM users WHERE name = ? COLLATE NOCASE",
            name.trim(),
        ) { rs ->
            val hash = rs.getBytes(4)
            val salt = rs.getBytes(5)
            val stored = if (hash != null && salt != null) PassphraseHasher.Hash(hash, salt, rs.getInt(6)) else null
            User(rs.getString(1), rs.getString(2), Role.of(rs.getString(3))) to stored
        }.singleOrNull()
        if (row?.second == null) {
            hasher.burn(passphrase)
            return null
        }
        val stored = row.second!!
        return PasswordProof(row.first, stored.hash).takeIf { hasher.verify(passphrase, stored) }
    }

    internal fun openSession(proof: PasswordProof, deviceName: String, sessions: SessionStore): IssuedSession? =
        db.writeTransaction { c ->
            if (c.query("SELECT 1 FROM users WHERE id = ? AND passphrase_hash = ?", proof.user.id, proof.hash) { 1 }.isEmpty()) {
                return@writeTransaction null
            }
            sessions.create(c, proof.user.id, deviceName)
        }

    fun createInvite(ownerId: String, email: String): Invite {
        val address = normalizeEmail(email) ?: throw ApiError(400, "invalid_email")
        val id = Secrets.id()
        val code = Secrets.code(INVITE_CODE_LENGTH)
        val now = nowMillis()
        val expiresAt = now + INVITE_TTL_MILLIS
        db.update(
            "INSERT INTO invites (id, code_hash, created_by, created_at, expires_at, email) VALUES (?, ?, ?, ?, ?, ?)",
            id, Secrets.sha256(code), ownerId, now, expiresAt, address,
        )
        return Invite(id, Secrets.formatCode(code), expiresAt)
    }

    /**
     * Creates a member from an invitation. A wrong, used or expired code is 400 `invalid_invite` (the same answer for
     * all three); a taken name is 409 `name_taken`.
     */
    internal fun join(
        code: String, name: String, passphrase: String, accessEmail: String?, directLoopback: Boolean,
        deviceName: String, sessions: SessionStore,
    ): Pair<User, IssuedSession> {
        val cleanName = checkName(name)
        checkPassphrase(passphrase)
        val bare = Secrets.normalizeCode(code, INVITE_CODE_LENGTH) ?: throw ApiError(400, "invalid_invite")
        val codeHash = Secrets.sha256(bare)
        val hash = hasher.hash(passphrase)
        return try {
            db.writeTransaction { c ->
                val now = nowMillis()
                val (inviteId, email) = c.query(
                    "SELECT id, email FROM invites WHERE code_hash = ? AND used_at IS NULL AND expires_at > ?",
                    codeHash, now,
                ) { it.getString(1) to it.getString(2) }.singleOrNull() ?: throw ApiError(400, "invalid_invite")
                if (!directLoopback && (email == null || accessEmail != email)) throw ApiError(403, "invite_email_mismatch")
                val taken = c.query("SELECT 1 FROM users WHERE name = ? COLLATE NOCASE", cleanName) { 1 }.isNotEmpty()
                if (taken) throw ApiError(409, "name_taken")
                val user = insertUser(c, cleanName, Role.MEMBER, hash)
                val used = c.update(
                    "UPDATE invites SET used_at = ?, used_by = ?, email = NULL WHERE id = ? AND used_at IS NULL",
                    now, user.id, inviteId,
                )
                if (used != 1) throw ApiError(400, "invalid_invite")
                user to sessions.create(c, user.id, deviceName)
            }
        } catch (e: SQLException) {
            if (e.isUniqueViolation()) throw ApiError(409, "name_taken") else throw e
        }
    }

    fun pendingInvites(ownerId: String): List<PendingInvite> = db.query(
        "SELECT id, email, expires_at FROM invites WHERE created_by = ? AND used_at IS NULL AND expires_at > ? " +
            "ORDER BY expires_at DESC, id",
        ownerId, nowMillis(),
    ) { PendingInvite(it.getString(1), it.getString(2), it.getLong(3)) }

    fun revokeInvite(ownerId: String, id: String): Boolean = db.update(
        "DELETE FROM invites WHERE id = ? AND created_by = ? AND used_at IS NULL AND expires_at > ?",
        id, ownerId, nowMillis(),
    ) == 1

    fun members(): List<MemberSummary> = db.query(
        """SELECT u.id, u.name, u.role, u.created_at, MAX(s.last_used_at),
            COUNT(CASE WHEN s.revoked_at IS NULL AND s.expires_at > ? THEN 1 END)
            FROM users u LEFT JOIN sessions s ON s.user_id = u.id WHERE u.name IS NOT NULL
            GROUP BY u.id ORDER BY u.role DESC, u.created_at, u.id""",
        nowMillis(),
    ) { rs ->
        val lastSeen = rs.getLong(5).let { if (rs.wasNull()) null else it }
        MemberSummary(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), lastSeen, rs.getInt(6))
    }

    fun removeMember(id: String): Set<String> = db.writeTransaction { c ->
        val sessions = c.query("SELECT id FROM sessions WHERE user_id = ?", id) { it.getString(1) }.toSet()
        if (c.update("DELETE FROM users WHERE id = ? AND role = 'member'", id) != 1) throw ApiError(404, "not_found")
        sessions
    }

    internal fun changePassphrase(
        principal: SessionPrincipal, proof: PasswordProof, current: String, next: String, sessions: SessionStore,
    ): Set<String> {
        checkPassphrase(next)
        if (next == current) throw ApiError(400, "passphrase_unchanged")
        val hash = hasher.hash(next)
        return db.transaction { c ->
            val changed = c.update(
                "UPDATE users SET passphrase_hash = ?, passphrase_salt = ?, passphrase_iterations = ? " +
                    "WHERE id = ? AND passphrase_hash = ? AND EXISTS (SELECT 1 FROM sessions " +
                    "WHERE id = ? AND user_id = ? AND revoked_at IS NULL AND expires_at > ?)",
                hash.hash, hash.salt, hash.iterations, principal.userId, proof.hash,
                principal.sessionId, principal.userId, nowMillis(),
            )
            if (changed != 1) throw ApiError(403, "incorrect_passphrase")
            sessions.revokeOthers(c, principal.userId, principal.sessionId)
        }
    }

    private fun insertUser(c: Connection, name: String, role: Role, hash: PassphraseHasher.Hash): User {
        val user = User(Secrets.id(), name, role)
        c.update(
            "INSERT INTO users (id, created_at, name, role, passphrase_hash, passphrase_salt, passphrase_iterations) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
            user.id, nowMillis(), user.name, role.wire, hash.hash, hash.salt, hash.iterations,
        )
        return user
    }

    companion object {
        const val INVITE_CODE_LENGTH = 12
        const val INVITE_TTL_MILLIS = 24 * 60 * 60 * 1000L
        const val MAX_NAME_LENGTH = 40
        private val EMAIL = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")

        internal fun normalizeEmail(email: String): String? =
            email.trim().lowercase().takeIf { it.length <= 254 && it.none(Char::isISOControl) && EMAIL.matches(it) }

        /** A display name: trimmed, 1 to 40 characters, no control characters. 400 `invalid_name` otherwise. */
        fun checkName(name: String): String {
            val clean = name.trim()
            if (clean.isEmpty() || clean.length > MAX_NAME_LENGTH || clean.any { it.isISOControl() }) {
                throw ApiError(400, "invalid_name")
            }
            return clean
        }

        /** At least 12 characters (code points), at most 1024. 400 `weak_passphrase` otherwise. */
        fun checkPassphrase(passphrase: String) {
            val length = passphrase.codePointCount(0, passphrase.length)
            if (length < PassphraseHasher.MIN_LENGTH || passphrase.length > PassphraseHasher.MAX_LENGTH) {
                throw ApiError(400, "weak_passphrase")
            }
        }
    }
}

private fun SQLException.isUniqueViolation(): Boolean = message.orEmpty().contains("UNIQUE", ignoreCase = true)
