package com.sokoul.server

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset

/** openspec/changes/updates-and-recovery D1–D2: sealed daily backups and the restore. */
class BackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val checker = CredentialChecker { _, _ -> com.sokoul.credentials.CheckResult(com.sokoul.credentials.Verdict.Accepted, 200) }

    private class Home(val dataDir: File, val keyDir: File) {
        val vaultKey = File(keyDir, "vault.key")
        val backupKey = File(keyDir, "backup.key")
    }

    private fun home(): Home = Home(tmp.newFolder(), tmp.newFolder())

    private fun services(h: Home, db: Database) =
        Services(db, { 1_800_000_000_000L }, PassphraseHasher(1_000), vaultKeyFile = h.vaultKey, credentialChecker = checker)

    @Test fun `a backup restores the accounts and the stored keys on a new PC`() {
        val old = home()
        val db = Database.open(old.dataDir)
        val s = services(old, db)
        val owner = s.accounts.createOwner("Ana", "correct horse battery")
        runBlocking { s.vault.put(owner.id, "tmdb", "fixture-tmdb-key-0001") }
        val backup = Backups(db, old.vaultKey, old.backupKey, File(old.dataDir, "backups"), zone = ZoneOffset.UTC).make()
        assertTrue(backup.name.matches(Regex("sokoul-server-\\d{8}-\\d{6}\\.sokbak")))
        // Sealed: neither the name nor the key reads in the file.
        val raw = String(backup.readBytes(), Charsets.ISO_8859_1)
        assertFalse(raw.contains("fixture-tmdb-key-0001"))
        assertFalse(raw.contains("Ana"))

        // A new PC: an empty data folder, no vault key, only the backup and the backup key.
        val fresh = home()
        val done = Backups.restore(backup, old.backupKey.readBytes(), fresh.dataDir, fresh.vaultKey, withKey = false)
        assertNull(done.keptDatabase)
        assertTrue(done.vaultKeyWritten)
        val restored = services(fresh, Database.open(fresh.dataDir))
        assertTrue(restored.accounts.hasUsers())
        assertEquals("fixture-tmdb-key-0001", restored.vault.reveal(owner.id, "tmdb"))
    }

    @Test fun `a changed byte or a wrong key is refused and nothing is touched`() {
        val h = home()
        val db = Database.open(h.dataDir)
        services(h, db).accounts.createOwner("Ana", "correct horse battery")
        val backup = Backups(db, h.vaultKey, h.backupKey, File(h.dataDir, "backups")).make()
        val target = home()
        File(target.dataDir, Database.FILE_NAME).writeText("current")

        val bytes = backup.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        val changed = File(tmp.newFolder(), backup.name).apply { writeBytes(bytes) }
        for ((file, key) in listOf(changed to h.backupKey.readBytes(), backup to ByteArray(32))) {
            try {
                Backups.restore(file, key, target.dataDir, target.vaultKey, withKey = true)
                fail("must refuse")
            } catch (e: BackupException) {
                assertEquals("wrong_key_or_changed", e.code)
            }
        }
        assertEquals("current", File(target.dataDir, Database.FILE_NAME).readText())
        assertFalse(target.vaultKey.exists())
        try {
            Backups.restore(File(tmp.newFolder(), "x.sokbak").apply { writeText("hello") }, h.backupKey.readBytes(), target.dataDir, target.vaultKey, false)
            fail("must refuse")
        } catch (e: BackupException) {
            assertEquals("not_a_backup", e.code)
        }
    }

    @Test fun `a different vault key is refused without with-key, then replaced and kept aside with it`() {
        val h = home()
        val db = Database.open(h.dataDir)
        services(h, db).also { it.accounts.createOwner("Ana", "correct horse battery"); it.vault }
        val backup = Backups(db, h.vaultKey, h.backupKey, File(h.dataDir, "backups")).make()
        // The documented new-PC order: the server's first start already wrote a database and its own vault key.
        val target = home()
        File(target.dataDir, Database.FILE_NAME).writeText("old")
        File(target.dataDir, Database.FILE_NAME + "-wal").writeText("old wal")
        target.vaultKey.writeBytes(ByteArray(32) { 7 })

        val refused = runCatching { Backups.restore(backup, h.backupKey.readBytes(), target.dataDir, target.vaultKey, withKey = false) }
        assertEquals("vault_key_differs", (refused.exceptionOrNull() as BackupException).code)
        assertEquals("old", File(target.dataDir, Database.FILE_NAME).readText())
        assertEquals("old wal", File(target.dataDir, Database.FILE_NAME + "-wal").readText())
        assertTrue(target.vaultKey.readBytes().all { it == 7.toByte() })

        val done = Backups.restore(backup, h.backupKey.readBytes(), target.dataDir, target.vaultKey, withKey = true, nowMillis = 1_900_000_000_000L)
        assertTrue(done.keptDatabase!!.name.startsWith("sokoul-server.db.before-restore-"))
        // SQLite finds the kept copy's WAL under its own naming (<file>-wal).
        assertEquals("old wal", File(target.dataDir, done.keptDatabase.name + "-wal").readText())
        assertTrue(done.vaultKeyWritten)
        assertTrue(done.keptVaultKey!!.readBytes().all { it == 7.toByte() })
        assertTrue(h.vaultKey.readBytes().contentEquals(target.vaultKey.readBytes()))
        assertTrue(Services(Database.open(target.dataDir), { 1_800_000_000_000L }, PassphraseHasher(1_000), vaultKeyFile = target.vaultKey, credentialChecker = checker).accounts.hasUsers())

        // The same key already in place: no --with-key needed, nothing written.
        val again = Backups.restore(backup, h.backupKey.readBytes(), target.dataDir, target.vaultKey, withKey = false, nowMillis = 1_900_000_100_000L)
        assertFalse(again.vaultKeyWritten)
    }

    @Test fun `a backup cut short leaves no plain copy, and the overview does not count one`() {
        val h = home()
        val db = Database.open(h.dataDir)
        services(h, db).accounts.createOwner("Ana", "correct horse battery")
        val dir = File(h.dataDir, "backups").apply { mkdirs() }
        File(dir, ".snapshot-left.tmp").writeText("plain")
        File(dir, ".sokoul-server-20260101-000000.sokbak.tmp").writeText("half")
        Backups(db, h.vaultKey, h.backupKey, dir).make()
        assertEquals(listOf(Backups.EXTENSION), dir.listFiles()!!.map { "." + it.name.substringAfterLast('.') }.distinct())
    }

    @Test fun `one backup a day, the fourteen newest kept, a copy in the second folder`() {
        val h = home()
        val db = Database.open(h.dataDir)
        services(h, db).accounts.createOwner("Ana", "correct horse battery")
        var now = 1_800_000_000_000L
        val second = tmp.newFolder()
        val dir = File(h.dataDir, "backups")
        val handMade = File(dir.apply { mkdirs() }, "sokoul-server-20200101-000000.db").apply { writeText("by hand") }
        val backups = Backups(db, h.vaultKey, h.backupKey, dir, second, { now }, zone = ZoneOffset.UTC)

        assertNotNull(backups.makeIfDue())
        now += 23 * 3_600_000L
        assertNull(backups.makeIfDue())
        now += 2 * 3_600_000L
        assertNotNull(backups.makeIfDue())
        repeat(20) { now += Backups.DAY; backups.makeIfDue() }

        val sealed = dir.listFiles { f -> f.name.endsWith(Backups.EXTENSION) }!!
        assertEquals(14, sealed.size)
        assertEquals(14, second.listFiles { f -> f.name.endsWith(Backups.EXTENSION) }!!.size)
        assertTrue("a hand-made copy is never pruned", handMade.exists())
        assertEquals(now - now % 1000, backups.newestAt())
    }
}
