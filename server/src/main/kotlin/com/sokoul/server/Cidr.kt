package com.sokoul.server

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** An address block such as `192.168.0.0/24` (THREAT_MODEL S4: `lan.subnets`). Parsed from a literal, never looked up. */
class Cidr private constructor(private val network: ByteArray, private val prefix: Int, private val text: String) {
    fun contains(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size != network.size) return false
        var bits = prefix
        for (i in bytes.indices) {
            if (bits <= 0) return true
            val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
            if ((bytes[i].toInt() and mask) != (network[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }

    override fun toString(): String = text

    companion object {
        private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

        /** `192.168.0.0/24`, `100.64.0.0/10`, `fd00::/8`; null when it is not one. */
        fun parse(raw: String): Cidr? {
            val text = raw.trim()
            val (host, bits) = text.split('/').takeIf { it.size == 2 } ?: return null
            val literal = IPV4.matches(host) || (host.contains(':') && host.all { it.isLetterOrDigit() || it == ':' })
            if (!literal) return null
            val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return null
            val max = if (address is Inet4Address) 32 else 128
            val prefix = bits.toIntOrNull()?.takeIf { it in 0..max } ?: return null
            return Cidr(address.address, prefix, text)
        }

        /** Every `a/b` in a comma list, or an error naming the bad one. */
        fun parseList(raw: String): List<Cidr> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map {
            parse(it) ?: throw IllegalArgumentException("lan.subnets: '$it' is not an address block such as 192.168.0.0/24")
        }

        /**
         * The address other devices at home use: this machine's first private IPv4 inside [subnets] (or any private
         * one when the list is empty). Null when there is none.
         */
        fun homeAddress(subnets: List<Cidr>): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { a -> if (subnets.isEmpty()) a.isSiteLocalAddress else subnets.any { it.contains(a) } }
                ?.hostAddress
        }.getOrNull()
    }
}
