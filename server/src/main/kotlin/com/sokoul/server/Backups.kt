package com.sokoul.server

import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.DriverManager
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The server's own backups (openspec/changes/updates-and-recovery D1): once a day, the database and the vault key in
 * one file sealed with AES-256-GCM under the backup key, which is not the vault key. The 14 newest are kept, and a
 * second copy may go to [copyTo] (an external disk). Nothing here logs a key or a path inside the user's data.
 */
class Backups(
    private val db: Database,
    private val vaultKeyFile: File,
    private val keyFile: File,
    val dir: File,
    private val copyTo: File? = null,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val keep: Int = KEEP,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    /** Writes a new backup now and returns it. */
    @Synchronized
    fun make(): File {
        dir.mkdirs()
        val stamp = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis()), zone).format(NAME_TIME)
        val target = File(dir, "sokoul-server-$stamp$EXTENSION")
        val snapshot = File(dir, ".snapshot-${Secrets.id()}.db")
        try {
            // A consistent copy while the server keeps writing (WAL): SQLite's own VACUUM INTO.
            db.update("VACUUM INTO '" + snapshot.absolutePath.replace("'", "''") + "'")
            val plain = zip(snapshot.readBytes(), vaultKeyFile.takeIf { it.isFile }?.readBytes())
            val sealed = seal(VaultKeyFile.loadOrCreate(keyFile), plain)
            val tmp = File(dir, ".${target.name}.tmp")
            tmp.writeBytes(sealed)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            snapshot.delete()
        }
        copyTo?.let { other ->
            runCatching {
                other.mkdirs()
                target.copyTo(File(other, target.name), overwrite = true)
                prune(other)
            }.onFailure { log.warn("Backup copy to the second folder failed: {}", it.javaClass.simpleName) }
        }
        prune(dir)
        return target
    }

    /** The newest sealed backup's time, from its name; null when there is none. */
    fun newestAt(): Long? = sealedIn(dir).maxOfOrNull(::timeOf)

    /** Makes a backup when the newest is older than a day (the hourly check); returns it, or null when none was due. */
    fun makeIfDue(): File? {
        val newest = newestAt()
        if (newest != null && nowMillis() - newest < DAY) return null
        return make()
    }

    private fun prune(folder: File) {
        sealedIn(folder).sortedByDescending(::timeOf).drop(keep).forEach { it.delete() }
    }

    private fun sealedIn(folder: File): List<File> =
        folder.listFiles { f -> f.isFile && f.name.startsWith("sokoul-server-") && f.name.endsWith(EXTENSION) }.orEmpty().toList()

    private fun timeOf(file: File): Long =
        Regex("(\\d{8}-\\d{6})").find(file.name)?.groupValues?.get(1)
            ?.let { runCatching { LocalDateTime.parse(it, NAME_TIME).atZone(zone).toInstant().toEpochMilli() }.getOrNull() }
            ?: file.lastModified()

    /** What a restore put in place. */
    data class Restored(val database: File, val keptDatabase: File?, val vaultKeyWritten: Boolean, val keptVaultKey: File?)

    companion object {
        private val log = LoggerFactory.getLogger(Backups::class.java)
        const val EXTENSION = ".sokbak"
        const val KEEP = 14
        const val DAY = 24 * 3_600_000L
        private val MAGIC = "SOKBAK1\n".toByteArray(Charsets.US_ASCII)
        private const val NONCE = 12
        private const val DB_ENTRY = "sokoul-server.db"
        private const val KEY_ENTRY = "vault.key"
        private val NAME_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        fun seal(key: ByteArray, plain: ByteArray): ByteArray {
            val nonce = Secrets.bytes(NONCE)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(MAGIC)
            return MAGIC + nonce + cipher.doFinal(plain)
        }

        /** The plain bytes, or [BackupException] for a file that is not a backup, a wrong key or a changed byte. */
        fun open(key: ByteArray, sealed: ByteArray): ByteArray {
            if (sealed.size < MAGIC.size + NONCE + 16 || !sealed.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
                throw BackupException("not_a_backup")
            }
            val nonce = sealed.copyOfRange(MAGIC.size, MAGIC.size + NONCE)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(MAGIC)
            return try {
                cipher.doFinal(sealed, MAGIC.size + NONCE, sealed.size - MAGIC.size - NONCE)
            } catch (_: AEADBadTagException) {
                throw BackupException("wrong_key_or_changed")
            }
        }

        private fun zip(database: ByteArray, vaultKey: ByteArray?): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry(DB_ENTRY)); z.write(database); z.closeEntry()
                if (vaultKey != null) { z.putNextEntry(ZipEntry(KEY_ENTRY)); z.write(vaultKey); z.closeEntry() }
            }
            return out.toByteArray()
        }

        private fun unzip(plain: ByteArray): Map<String, ByteArray> {
            val entries = HashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(plain)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name == DB_ENTRY || e.name == KEY_ENTRY) entries[e.name] = z.readBytes()
                }
            }
            return entries
        }

        /**
         * Puts [backup] in place in [dataDir] (D2). The caller checks first that the server is stopped. The current
         * database (and its -wal/-shm) is kept aside as `.before-restore-<time>`; the vault key is written only when
         * missing or with [withKey], the old one kept aside the same way.
         */
        fun restore(backup: File, key: ByteArray, dataDir: File, vaultKeyFile: File, withKey: Boolean, nowMillis: Long = System.currentTimeMillis()): Restored {
            val entries = unzip(open(key, backup.readBytes()))
            val database = entries[DB_ENTRY] ?: throw BackupException("no_database")
            dataDir.mkdirs()
            val incoming = File(dataDir, ".restore-${Secrets.id()}.db")
            try {
                incoming.writeBytes(database)
                if (!integrityOk(incoming)) throw BackupException("database_damaged")
                val stamp = NAME_TIME.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault()))
                val target = File(dataDir, Database.FILE_NAME)
                var kept: File? = null
                if (target.exists()) {
                    kept = File(dataDir, "${Database.FILE_NAME}.before-restore-$stamp")
                    Files.move(target.toPath(), kept.toPath())
                }
                for (suffix in listOf("-wal", "-shm")) {
                    val side = File(dataDir, Database.FILE_NAME + suffix)
                    if (side.exists()) Files.move(side.toPath(), File(dataDir, "${Database.FILE_NAME}$suffix.before-restore-$stamp").toPath())
                }
                Files.move(incoming.toPath(), target.toPath())

                val vaultKey = entries[KEY_ENTRY]
                var keyWritten = false
                var keptKey: File? = null
                if (vaultKey != null && (withKey || !vaultKeyFile.exists())) {
                    vaultKeyFile.absoluteFile.parentFile?.mkdirs()
                    if (vaultKeyFile.exists()) {
                        keptKey = File(vaultKeyFile.absoluteFile.parentFile, "${vaultKeyFile.name}.before-restore-$stamp")
                        Files.move(vaultKeyFile.toPath(), keptKey.toPath())
                    }
                    vaultKeyFile.writeBytes(vaultKey)
                    VaultKeyFile.restrictToOwner(vaultKeyFile.toPath())
                    keyWritten = true
                }
                return Restored(target, kept, keyWritten, keptKey)
            } finally {
                incoming.delete()
            }
        }

        private fun integrityOk(file: File): Boolean = runCatching {
            DriverManager.getConnection("jdbc:sqlite:" + file.absolutePath).use { c ->
                c.createStatement().use { st -> st.executeQuery("PRAGMA integrity_check").use { rs -> rs.next() && rs.getString(1) == "ok" } }
            }
        }.getOrDefault(false)
    }
}

/** A backup that cannot be used; [code] says why, without a path or a key. */
class BackupException(val code: String) : Exception(code)
