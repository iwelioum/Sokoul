package com.sokoul.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import org.slf4j.LoggerFactory
import kotlin.system.exitProcess

private val log = LoggerFactory.getLogger("com.sokoul.server.Main")

fun main(args: Array<String>) {
    // Owner commands (updates-and-recovery): backup, restore, update-key, sign-update. They exit when done.
    if (args.isNotEmpty()) exitProcess(Commands.run(args))
    val config = try {
        ServerConfig.load()
    } catch (e: IllegalArgumentException) {
        log.error("Invalid server configuration: {}", e.message)
        exitProcess(2)
    }
    val db = Database.open(config.dataDir)
    log.info("Database {} at schema {}", db.file.name, db.schemaVersion())
    log.info(
        "Private access: {}",
        config.access?.let { "Cloudflare Access (${it.teamDomain})" }
            ?: if (config.lan) "loopback and private LAN only" else "loopback only",
    )

    val ffmpeg = Remuxer.find(config.ffmpegPath)
    log.info("ffmpeg: {}", ffmpeg ?: "not found (MKV and AC3/DTS audio will not be remuxed for Safari)")
    val services = Services(
        db, vaultKeyFile = config.vaultKeyFile, remuxer = Remuxer(ffmpeg, java.io.File(config.dataDir, "remux")),
        sportsBase = config.sportsBase, sportsKey = config.sportsAccessKey,
    )
    val webDir = config.webDir ?: WebFiles.locate()
    log.info("Web client: {}", webDir ?: "not found (set web.dir)")
    // The vault opens now: its key file is created on the first start, and a missing or wrong one stops the server here.
    try {
        services.vault
    } catch (e: IllegalStateException) {
        log.error("Credentials vault: {}", e.message)
        exitProcess(3)
    }
    log.info("Credentials vault key file {}", config.vaultKeyFile)
    if (config.vaultKeyFile.toPath().startsWith(db.file.absoluteFile.parentFile.toPath())) {
        log.warn("The vault key file is in the data folder: keep its backup apart from the database's (docs/server.md)")
    }
    if (config.backupKeyFile.toPath().startsWith(db.file.absoluteFile.parentFile.toPath())) {
        // A sealed backup holds the vault key: the backup key opens it, so its copy belongs on another drive.
        log.warn("The backup key is in the data folder, beside the backups: copy it to a separate drive (.\\tools\\server.ps1 export-backup-key)")
    }
    if (!services.accounts.hasUsers()) {
        log.info("No account yet: create the owner from this PC with POST /api/setup (see docs/server.md)")
    }

    val server = embeddedServer(Netty, port = config.port, host = config.bind) {
        module(config, services, webDir = webDir)
    }
    Runtime.getRuntime().addShutdownHook(Thread({
        log.info("Stopping Sokoul server")
        server.stop(gracePeriodMillis = 1_000, timeoutMillis = 5_000)
    }, "sokoul-server-shutdown"))

    server.start(wait = false)
    log.info("Sokoul server on http://{}:{}", config.bind, config.port)

    // The daily sealed backup (updates-and-recovery D1): checked 2 minutes after start, then every hour.
    val backups = Backups(db, config.vaultKeyFile, config.backupKeyFile, java.io.File(config.dataDir, "backups"), config.backupCopyTo)
    java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sokoul-backups").apply { isDaemon = true } }
        .scheduleWithFixedDelay({
            runCatching { backups.makeIfDue()?.let { log.info("Backup written: {}", it.name) } }
                .onFailure { log.warn("Daily backup failed: {}", it.javaClass.simpleName) }
        }, 2, 60, java.util.concurrent.TimeUnit.MINUTES)
    Thread.currentThread().join()
}
