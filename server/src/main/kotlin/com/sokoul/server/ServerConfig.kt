package com.sokoul.server

import java.io.File
import java.util.Properties

/**
 * Start-up settings of the server.
 *
 * Read from a properties file (path in `SOKOUL_SERVER_CONFIG`, default `%LOCALAPPDATA%\SokoulServer\server.properties`
 * on Windows and `~/.sokoul-server/server.properties` elsewhere), then overridden by environment variables:
 *
 * | key                 | env                                  | default                       |
 * |---------------------|--------------------------------------|-------------------------------|
 * | `port`              | `SOKOUL_SERVER_PORT`                 | 25570                         |
 * | `bind`              | `SOKOUL_SERVER_BIND`                 | 127.0.0.1 (0.0.0.0 with lan)  |
 * | `lan`               | `SOKOUL_SERVER_LAN`                  | false                         |
 * | `dataDir`           | `SOKOUL_SERVER_DATA_DIR`             | the config file's folder      |
 * | `access.teamDomain` | `SOKOUL_SERVER_ACCESS_TEAM_DOMAIN`   | unset (local-only mode)       |
 * | `access.audience`   | `SOKOUL_SERVER_ACCESS_AUDIENCE`      | unset (local-only mode)       |
 * | `vault.keyFile`     | `SOKOUL_SERVER_VAULT_KEY_FILE`       | `vault.key` next to the config |
 * | `web.dir`           | `SOKOUL_SERVER_WEB_DIR`              | `web/` of the checkout or the install |
 * | `ffmpeg.path`       | `SOKOUL_SERVER_FFMPEG`               | `ffmpeg` on PATH, if any      |
 * | `remote.video`      | `SOKOUL_SERVER_REMOTE_VIDEO`         | `false`: no video through the tunnel |
 * | `sports.legacyEnabled` | `SOKOUL_SERVER_SPORTS_LEGACY_ENABLED` | `true` |
 * | `lan.subnets`       | `SOKOUL_SERVER_LAN_SUBNETS`          | every private range, when `lan` is on |
 * | `lan.url`           | `SOKOUL_SERVER_LAN_URL`              | `http://<this PC's home address>:<port>` |
 *
 * [toString] never prints the Access audience; nothing here should reach a log in clear.
 */
class ServerConfig(
    val port: Int,
    val bind: String,
    val lan: Boolean,
    val dataDir: File,
    val access: AccessConfig?,
    val configFile: File?,
    /** The credentials vault's master key (32 bytes, owner-only). Keep it out of the data folder's backups. */
    val vaultKeyFile: File,
    /** The web client's folder when set (`web.dir`); [WebFiles.locate] looks for `web/` otherwise. */
    val webDir: File? = null,
    /** The ffmpeg program when set (`ffmpeg.path`); otherwise `ffmpeg` is looked for on PATH. */
    val ffmpegPath: String? = null,
    val sportsBase: String? = "http://127.0.0.1:25565",
    val sportsAccessKey: String? = null,
    /**
     * Whether video may be relayed to a caller that came through Cloudflare. Off by default: Cloudflare's terms
     * reserve serving video on its network to paid products (docs/security/THREAT_MODEL.md, S10).
     */
    val remoteVideo: Boolean = false,
    /** With `lan` on, only these blocks pass the network lock without Access; empty = every private range. */
    val lanSubnets: List<Cidr> = emptyList(),
    /** The address phones at home open for video (shown when remote video is refused); null when `lan` is off. */
    val lanUrl: String? = null,
    /** The key that seals the daily backups (`backup.keyFile`); by default `backup.key` beside the vault key. */
    val backupKeyFile: File = File(vaultKeyFile.absoluteFile.parentFile, "backup.key"),
    /** A second folder that receives a copy of each backup (`backup.copyTo`), for example on an external disk. */
    val backupCopyTo: File? = null,
) {
    /** Cloudflare Access settings; present only when both the team domain and the audience are set. */
    class AccessConfig(val teamDomain: String, val audience: String) {
        val issuer: String get() = "https://$teamDomain"
        val certsUrl: String get() = "https://$teamDomain/cdn-cgi/access/certs"
        override fun toString(): String = "AccessConfig(teamDomain=$teamDomain, audience=<redacted>)"
    }

    override fun toString(): String =
        "ServerConfig(port=$port, bind=$bind, lan=$lan, lanSubnets=$lanSubnets, dataDir=$dataDir, access=${access ?: "off"})"

    companion object {
        const val DEFAULT_PORT = 25570
        const val DEFAULT_BIND = "127.0.0.1"
        const val LAN_BIND = "0.0.0.0"
        const val VAULT_KEY_FILE_NAME = "vault.key"

        private val ENV = mapOf(
            "port" to "SOKOUL_SERVER_PORT",
            "bind" to "SOKOUL_SERVER_BIND",
            "lan" to "SOKOUL_SERVER_LAN",
            "dataDir" to "SOKOUL_SERVER_DATA_DIR",
            "access.teamDomain" to "SOKOUL_SERVER_ACCESS_TEAM_DOMAIN",
            "access.audience" to "SOKOUL_SERVER_ACCESS_AUDIENCE",
            "vault.keyFile" to "SOKOUL_SERVER_VAULT_KEY_FILE",
            "web.dir" to "SOKOUL_SERVER_WEB_DIR",
            "ffmpeg.path" to "SOKOUL_SERVER_FFMPEG",
            "sports.base" to "SOKOUL_SERVER_SPORTS_BASE",
            "sports.accessKey" to "SOKOUL_SERVER_SPORTS_ACCESS_KEY",
            "sports.legacyEnabled" to "SOKOUL_SERVER_SPORTS_LEGACY_ENABLED",
            "remote.video" to "SOKOUL_SERVER_REMOTE_VIDEO",
            "lan.subnets" to "SOKOUL_SERVER_LAN_SUBNETS",
            "lan.url" to "SOKOUL_SERVER_LAN_URL",
            "backup.keyFile" to "SOKOUL_SERVER_BACKUP_KEY_FILE",
            "backup.copyTo" to "SOKOUL_SERVER_BACKUP_COPY_TO",
        )

        private val HOST = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

        /** The default config file for this OS, from `SOKOUL_SERVER_CONFIG` first. */
        fun defaultConfigFile(
            env: Map<String, String> = System.getenv(),
            osName: String = System.getProperty("os.name").orEmpty(),
            userHome: String = System.getProperty("user.home").orEmpty(),
        ): File {
            env["SOKOUL_SERVER_CONFIG"]?.takeIf { it.isNotBlank() }?.let { return File(it) }
            val windows = osName.startsWith("Windows", ignoreCase = true)
            val localAppData = env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }
            return if (windows && localAppData != null) {
                File(File(localAppData, "SokoulServer"), "server.properties")
            } else {
                File(File(userHome, ".sokoul-server"), "server.properties")
            }
        }

        /** Loads the config file (missing file = all defaults) and applies environment overrides. */
        fun load(
            env: Map<String, String> = System.getenv(),
            osName: String = System.getProperty("os.name").orEmpty(),
            userHome: String = System.getProperty("user.home").orEmpty(),
        ): ServerConfig {
            val file = defaultConfigFile(env, osName, userHome)
            val props = Properties()
            if (file.isFile) file.reader(Charsets.UTF_8).use { props.load(it) }
            return from(props, env, file)
        }

        /** Builds a config from [props] with [env] overrides. Throws [IllegalArgumentException] on bad values. */
        fun from(props: Properties, env: Map<String, String> = emptyMap(), configFile: File? = null): ServerConfig {
            fun value(key: String): String? =
                (env[ENV.getValue(key)] ?: props.getProperty(key))?.trim()?.takeIf { it.isNotEmpty() }

            val port = value("port")?.let { raw ->
                raw.toIntOrNull()?.takeIf { it in 1..65535 } ?: throw IllegalArgumentException("port must be 1-65535")
            } ?: DEFAULT_PORT
            fun flag(key: String): Boolean? = value(key)?.let { raw ->
                when (raw.lowercase()) {
                    "true", "yes", "1", "on" -> true
                    "false", "no", "0", "off" -> false
                    else -> throw IllegalArgumentException("$key must be true or false")
                }
            }
            val lan = flag("lan") ?: false
            val bind = value("bind") ?: if (lan) LAN_BIND else DEFAULT_BIND
            val dataDir = value("dataDir")?.let(::File)
                ?: configFile?.absoluteFile?.parentFile
                ?: File(System.getProperty("user.home"), ".sokoul-server")

            val teamDomain = value("access.teamDomain")
                ?.lowercase()?.removePrefix("https://")?.trimEnd('/')
            val audience = value("access.audience")
            val access = when {
                teamDomain == null && audience == null -> null
                teamDomain == null || audience == null ->
                    throw IllegalArgumentException("access.teamDomain and access.audience must be set together")
                !HOST.matches(teamDomain) -> throw IllegalArgumentException("access.teamDomain must be a host name")
                else -> AccessConfig(teamDomain, audience)
            }
            val vaultKeyFile = value("vault.keyFile")?.let(::File)
                ?: File(configFile?.absoluteFile?.parentFile ?: dataDir, VAULT_KEY_FILE_NAME)
            val webDir = value("web.dir")?.let { File(it).absoluteFile }
            val subnets = value("lan.subnets")?.let(Cidr::parseList).orEmpty()
            return ServerConfig(
                port, bind, lan, dataDir, access, configFile, vaultKeyFile.absoluteFile, webDir, value("ffmpeg.path"),
                sportsBase = if (flag("sports.legacyEnabled") != false) value("sports.base") ?: "http://127.0.0.1:25565" else null,
                sportsAccessKey = value("sports.accessKey"),
                remoteVideo = flag("remote.video") ?: false,
                lanSubnets = subnets,
                lanUrl = if (!lan) null else value("lan.url")?.trimEnd('/')
                    ?: Cidr.homeAddress(subnets)?.let { "http://$it:$port" },
                backupKeyFile = value("backup.keyFile")?.let { File(it).absoluteFile }
                    ?: File(vaultKeyFile.absoluteFile.parentFile, "backup.key"),
                backupCopyTo = value("backup.copyTo")?.let { File(it).absoluteFile },
            )
        }
    }
}
