package com.sokoul.server

import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import com.sokoul.pc.update.UpdateSigning

/**
 * The owner's commands (openspec/changes/updates-and-recovery), run as `server <command>` from tools/server.ps1.
 * They print names and counts only: never a key, never a stored value.
 */
object Commands {
    private const val USAGE = """Usage:
  server backup                                   Write a sealed backup now.
  server restore <file> [--key <backup.key>] [--with-key]
                                                  Put a backup in place (the server must be stopped). --with-key
                                                  replaces the vault key already here by the backup's (a new PC).
  server update-key --out <folder>                Create the update signing key; prints the public key.
  server sign-update --app <tv> --apk <file> --version <1.2.3> --key <update-signing.p8> [--code <n>] [--notes <text>] [--optional]
                                                  Publish an update for the devices: required unless --optional."""

    fun run(args: Array<String>): Int = try {
        when (args[0]) {
            "backup" -> backup()
            "restore" -> restore(args.drop(1))
            "update-key" -> updateKey(options(args.drop(1)))
            "sign-update" -> signUpdate(options(args.drop(1)))
            else -> { System.err.println(USAGE); 64 }
        }
    } catch (e: BackupException) {
        System.err.println("Backup refused: ${e.code}")
        if (e.code == "vault_key_differs") {
            System.err.println("This PC has another vault key than the backup's. On a new PC, run the restore again with --with-key (the current key is kept aside).")
        }
        5
    } catch (e: java.io.IOException) {
        // Disk full, a locked file: a restore has undone its moves (Backups.restore) before this.
        System.err.println("Refused, nothing changed: ${e.javaClass.simpleName}")
        6
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message ?: "Invalid arguments")
        System.err.println(USAGE)
        64
    }

    private fun options(args: List<String>): Map<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        while (i < args.size) {
            val name = args[i]
            require(name.startsWith("--")) { "Unexpected argument: $name" }
            if (name == "--with-key" || name == "--optional") { out[name.removePrefix("--")] = "true"; i++; continue }
            require(i + 1 < args.size) { "Missing value for $name" }
            out[name.removePrefix("--")] = args[i + 1]
            i += 2
        }
        return out
    }

    private fun backup(): Int {
        val config = ServerConfig.load()
        val db = Database.open(config.dataDir)
        val file = Backups(db, config.vaultKeyFile, config.backupKeyFile, File(config.dataDir, "backups"), config.backupCopyTo).make()
        println("Backup written: ${file.absolutePath}")
        println("Keep a copy of the backup key apart (it is not in the backup): ${config.backupKeyFile.absolutePath}")
        return 0
    }

    private fun restore(args: List<String>): Int {
        require(args.isNotEmpty() && !args[0].startsWith("--")) { "restore needs the backup file" }
        val file = File(args[0])
        require(file.isFile) { "No such backup: ${file.path}" }
        val opts = options(args.drop(1))
        val config = ServerConfig.load()
        if (answers(config.port)) {
            System.err.println("The server is running on port ${config.port}: stop it first (schtasks /End /TN \"Sokoul server\").")
            return 4
        }
        val keyFile = opts["key"]?.let(::File) ?: config.backupKeyFile
        require(keyFile.isFile) { "No backup key at ${keyFile.path}: pass --key with your copy of backup.key" }
        val key = keyFile.readBytes()
        require(key.size == VaultKeyFile.KEY_BYTES) { "The backup key must hold ${VaultKeyFile.KEY_BYTES} bytes" }
        val done = Backups.restore(file, key, config.dataDir, config.vaultKeyFile, withKey = opts["with-key"] == "true")
        println("Database restored: ${done.database.absolutePath}")
        done.keptDatabase?.let { println("The previous database is kept as ${it.name}") }
        if (done.vaultKeyWritten) println("Vault key restored: ${config.vaultKeyFile.absolutePath}")
        done.keptVaultKey?.let { println("The previous vault key is kept as ${it.name}") }
        return 0
    }

    private fun answers(port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 500) }
        true
    }.getOrDefault(false)

    private fun updateKey(opts: Map<String, String>): Int {
        val folder = File(opts["out"] ?: throw IllegalArgumentException("update-key needs --out <folder>"))
        val target = File(folder, "update-signing.p8")
        require(!target.exists()) { "${target.path} exists already: keep it, every device trusts it" }
        val pair = UpdateSigning.newKeyPair()
        folder.mkdirs()
        target.writeBytes(pair.private.encoded)
        VaultKeyFile.restrictToOwner(target.toPath())
        println("Private key written: ${target.absolutePath}")
        println("Public key, for SOKOUL_UPDATE_PUBLIC_KEY in the private keys file:")
        println(UpdateSigning.publicKeyText(pair.public))
        return 0
    }

    private fun signUpdate(opts: Map<String, String>): Int {
        val app = opts["app"] ?: throw IllegalArgumentException("sign-update needs --app")
        require(app in Updates.APPS) { "Unknown app: $app" }
        val apk = File(opts["apk"] ?: throw IllegalArgumentException("sign-update needs --apk"))
        require(apk.isFile) { "No such file: ${apk.path}" }
        val version = opts["version"] ?: throw IllegalArgumentException("sign-update needs --version")
        val code = UpdateSigning.versionCode(version)
        opts["code"]?.let { require(it.toIntOrNull() == code) { "--code $it does not match version $version ($code)" } }
        val key = File(opts["key"] ?: throw IllegalArgumentException("sign-update needs --key"))
        val config = ServerConfig.load()
        val required = opts["optional"] != "true"
        val published = Updates(File(config.dataDir, "updates"))
            .publish(app, apk, version, code, opts["notes"], UpdateSigning.loadPrivateKey(key.readBytes()), required = required)
        println("Published ${published.file} ($version, code $code) for $app, ${if (required) "required" else "optional"}")
        println("Folder: ${File(File(config.dataDir, "updates"), app).absolutePath}")
        return 0
    }
}
