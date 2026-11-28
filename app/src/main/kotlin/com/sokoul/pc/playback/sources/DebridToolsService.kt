package com.sokoul.pc.playback.sources
import com.sokoul.iptv.data.debrid.RdException
import com.sokoul.iptv.data.debrid.RealDebridApi
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

enum class HostDebridProvider(val id: String, val label: String) {
    REALDEBRID("realdebrid", "Real-Debrid"),
}
enum class DebridToolFailure { Configuration, InvalidLink, Unavailable, ProviderRefused }
class DebridToolException(val reason: DebridToolFailure) : Exception(reason.name)
data class DebridToolResult(val link: String, val filename: String, val filesize: Long, val host: String, val provider: HostDebridProvider) {
    val playable: Boolean get() = listOf(filename, link.substringBefore('?')).any {
        it.substringAfterLast('.', "").lowercase() in setOf("mp4", "mkv", "webm", "m3u8", "avi", "mov", "ts")
    }
}

/**
 * The host-link utility: a public file-host link unlocked with the user's own Real-Debrid key, by the app itself. It
 * does not create accounts or infer title identities.
 */
class DebridToolsService(private val realDebrid: RealDebridApi, private val hasKey: () -> Boolean) {
    /** The services this device can unlock with: Real-Debrid once its key is set. */
    fun providers(): List<HostDebridProvider> =
        if (hasKey()) listOf(HostDebridProvider.REALDEBRID) else fail(DebridToolFailure.Configuration)

    suspend fun unlock(link: String, provider: HostDebridProvider = HostDebridProvider.REALDEBRID): DebridToolResult {
        val input = link.trim()
        if (!publicLink(input)) fail(DebridToolFailure.InvalidLink)
        if (!hasKey()) fail(DebridToolFailure.Configuration)
        val unlocked = try {
            realDebrid.unrestrict(input)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: RdException) {
            fail(if (error.code in 400..499) DebridToolFailure.ProviderRefused else DebridToolFailure.Unavailable)
        } catch (_: Exception) {
            fail(DebridToolFailure.Unavailable)
        }
        if (!publicLink(unlocked.url)) fail(DebridToolFailure.ProviderRefused)
        val url = unlocked.url.toHttpUrlOrNull()
        val filename = unlocked.filename.ifBlank { url?.pathSegments?.lastOrNull().orEmpty() }.filterNot(Char::isISOControl).take(512)
        return DebridToolResult(unlocked.url, filename, unlocked.bytes.coerceAtLeast(0), url?.host.orEmpty().take(128), provider)
    }

    companion object {
        private fun fail(reason: DebridToolFailure): Nothing = throw DebridToolException(reason)
        internal fun publicLink(value: String): Boolean {
            if (value.length > 8192 || value.any { it.isWhitespace() || it.isISOControl() }) return false
            val url = value.toHttpUrlOrNull() ?: return false
            if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) return false
            // Reject explicit local targets without performing speculative network requests from the form.
            val host = url.host.lowercase()
            if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || !host.contains('.') && !host.contains(':')) return false
            if (host.contains(':') || host.matches(Regex("[0-9.]+"))) {
                val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
                if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress || address.isMulticastAddress) return false
                val bytes = address.address.map { it.toInt() and 255 }
                if (bytes.size == 16) return bytes[0] in 0x20..0x3f
                if (bytes[0] >= 224 || bytes[0] == 0 || bytes[0] == 100 && bytes[1] in 64..127 || bytes[0] == 198 && bytes[1] in 18..19) return false
            }
            return true
        }
    }
}
