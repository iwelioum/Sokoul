package com.sokoul.pc.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * One published version of an app (openspec/changes/updates-and-recovery D4). The device verifies the raw manifest
 * text it received, so the bytes signed are exactly the bytes checked.
 */
@Serializable
data class UpdateManifest(
    val app: String,
    val versionName: String,
    val versionCode: Int,
    val file: String,
    val size: Long,
    val sha256: String,
    val notes: String? = null,
    val publishedAt: Long = 0,
    /**
     * Devices below this code must update before anything else (openspec/changes/forced-updates D3); 0 = optional.
     * Inside the signature, so only the owner's key can require or waive a version.
     */
    val minVersionCode: Int = 0,
)

/** What `GET /api/updates/<app>` returns: the manifest as text and its signature. */
@Serializable
data class SignedManifest(val manifest: String, val signature: String)

/** ECDSA P-256 with SHA-256: available on every Android from API 26 and on the JVM, unlike Ed25519 before Android 13. */
object UpdateSigning {
    private const val ALGORITHM = "SHA256withECDSA"
    private val json = Json { ignoreUnknownKeys = true }

    fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    fun publicKeyText(key: PublicKey): String = Base64.getEncoder().encodeToString(key.encoded)

    fun loadPrivateKey(pkcs8: ByteArray): PrivateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))

    fun loadPublicKey(text: String): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(text.trim())))

    fun sign(manifest: UpdateManifest, key: PrivateKey): SignedManifest {
        val text = json.encodeToString(UpdateManifest.serializer(), manifest)
        val signature = Signature.getInstance(ALGORITHM).run {
            initSign(key)
            update(text.toByteArray(Charsets.UTF_8))
            sign()
        }
        return SignedManifest(text, Base64.getEncoder().encodeToString(signature))
    }

    /** The manifest when its signature verifies against [publicKeyText]; null for anything else, never an exception. */
    fun verify(signed: SignedManifest, publicKeyText: String): UpdateManifest? = runCatching {
        val ok = Signature.getInstance(ALGORITHM).run {
            initVerify(loadPublicKey(publicKeyText))
            update(signed.manifest.toByteArray(Charsets.UTF_8))
            verify(Base64.getDecoder().decode(signed.signature))
        }
        if (ok) json.decodeFromString(UpdateManifest.serializer(), signed.manifest) else null
    }.getOrNull()

    /** 1.2.3 → 10203; each part 0 to 99. */
    fun versionCode(version: String): Int {
        val parts = version.trim().split('.').map { it.toIntOrNull() ?: throw IllegalArgumentException("Version must be numbers: $version") }
        require(parts.size in 1..3 && parts.all { it in 0..99 }) { "Version must be like 1.2.3, each part 0 to 99: $version" }
        val (major, minor, patch) = parts + List(3 - parts.size) { 0 }
        return major * 10_000 + minor * 100 + patch
    }

    fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256Hex(file: java.io.File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
