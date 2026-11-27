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
        // Leftovers of a backup cut short (power loss): a plain snapshot must not stay beside the sealed files.
        dir.listFiles { f -> f.name.startsWith(".snapshot-") || (f.name.startsWith(".sokoul-server-") && f.name.endsWith(".tmp")) }
            ?.forEach { it.delete() }
        val snapshot = File(dir, ".snapshot-${Secrets.id()}.tmp")
        val tmp = File(dir, ".${target.name}.tmp")
        try {
            // A consistent copy while the server keeps writing (WAL): SQLite's own VACUUM INTO.
            db.update("VACUUM INTO '" + snapshot.absolutePath.replace("'", "''") + "'")
            val plain = zip(snapshot.readBytes(), vaultKeyFile.takeIf { it.isFile }?.readBytes())
            val sealed = seal(VaultKeyFile.loadOrCreate(keyFile), plain)
            tmp.writeBytes(sealed)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            snapshot.delete()
            tmp.delete()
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
         * Puts [backup] in place in [dataDir] (D2). The caller checks first that the server is stopped. Everything is
         * checked before a file moves: the seal, the database's integrity, and the vault key. A vault key already in
         * place that differs from the backup's is refused (`vault_key_differs`) unless [withKey] replaces it, since
         * the restored database cannot be read with another key. The current database (and its -wal/-shm, named so
         * SQLite still finds them) is kept aside as `.before-restore-<time>`, the replaced key the same way. If a move
         * fails, the moves done so far are undone.
         */
        fun restore(backup: File, key: ByteArray, dataDir: File, vaultKeyFile: File, withKey: Boolean, nowMillis: Long = System.currentTimeMillis()): Restored {
            val entries = unzip(open(key, backup.readBytes()))
            val database = entries[DB_ENTRY] ?: throw BackupException("no_database")
            val vaultKey = entries[KEY_ENTRY]
            val keyFile = vaultKeyFile.absoluteFile
            val writeKey = vaultKey != null && (withKey || !keyFile.exists())
            if (vaultKey != null && !writeKey && !keyFile.readBytes().contentEquals(vaultKey)) throw BackupException("vault_key_differs")
            dataDir.mkdirs()
            val incoming = File(dataDir, ".restore-${Secrets.id()}.tmp")
            val done = ArrayList<Pair<File, File>>() // (from, to), to undo in reverse order
            fun move(from: File, to: File) { Files.move(from.toPath(), to.toPath()); done += from to to }
            try {
                incoming.writeBytes(database)
                if (!integrityOk(incoming)) throw BackupException("database_damaged")
                val stamp = NAME_TIME.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault()))
                val target = File(dataDir, Database.FILE_NAME)
                var kept: File? = null
                if (target.exists()) {
                    kept = File(dataDir, "${Database.FILE_NAME}.before-restore-$stamp")
                    move(target, kept)
                }
                for (suffix in listOf("-wal", "-shm")) {
                    val side = File(dataDir, Database.FILE_NAME + suffix)
                    // Beside the kept copy under SQLite's own naming, so opening it replays its last writes.
                    if (side.exists()) move(side, File(dataDir, (kept?.name ?: "${Database.FILE_NAME}.before-restore-$stamp") + suffix))
                }
                move(incoming, target)

                var keptKey: File? = null
                if (writeKey) {
                    keyFile.parentFile?.mkdirs()
                    if (keyFile.exists()) {
                        keptKey = File(keyFile.parentFile, "${keyFile.name}.before-restore-$stamp")
                        move(keyFile, keptKey)
                    }
                    val tmpKey = File(keyFile.parentFile, ".${keyFile.name}.${Secrets.id()}.tmp")
                    tmpKey.writeBytes(vaultKey!!)
                    VaultKeyFile.restrictToOwner(tmpKey.toPath())
                    Files.move(tmpKey.toPath(), keyFile.toPath())
                }
                done.clear()
                return Restored(target, kept, writeKey, keptKey)
            } catch (e: Exception) {
                // Back as it was, newest move first: the restored copy returns to the incoming name (deleted below),
                // then the kept database, its side files and the key return to their places.
                if (done.isNotEmpty()) {
                    done.asReversed().forEach { (from, to) -> runCatching { if (!from.exists()) Files.move(to.toPath(), from.toPath()) } }
                }
                throw if (e is BackupException) e else BackupException("restore_failed")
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
