package org.opira.common.security

import arrow.core.raise.catch
import java.net.InetAddress
import java.net.URI

private const val BYTE_MASK = 0xFF
private const val IPV4_BYTE_COUNT = 4
private const val IPV6_BYTE_COUNT = 16
private const val IPV4_MAPPED_OFFSET = 12

private const val SUBNET_10 = 10
private const val SUBNET_127 = 127
private const val SUBNET_169 = 169
private const val SUBNET_254 = 254
private const val SUBNET_172 = 172
private const val SUBNET_172_MIN = 16
private const val SUBNET_172_MAX = 31
private const val SUBNET_192 = 192
private const val SUBNET_168 = 168
private const val SUBNET_100 = 100
private const val SUBNET_100_MIN = 64
private const val SUBNET_100_MAX = 127

private const val IPV6_ULA_MASK = 0xFE
private const val IPV6_ULA_PREFIX = 0xFC
private const val IPV6_MAPPED_BYTE_VALUE = 0xFF
private const val IPV4_MAPPED_PREFIX_LENGTH = 10
private const val IPV4_MAPPED_BYTE_10 = 10
private const val IPV4_MAPPED_BYTE_11 = 11

private val BLOCKED_HOST_SUFFIXES = listOf(
    ".local",
    ".internal",
    ".arpa",
    ".localhost"
)

private val BLOCKED_HOST_NAMES = setOf(
    "localhost",
    "metadata.google.internal",
    "metadata",
    "instance-data"
)

/**
 * Checks if a URL string is safe to request from server-side components (SSRF mitigation).
 * Rejects non-HTTP/HTTPS URLs, localhost, cloud metadata endpoints, loopback, link-local,
 * site-local (private RFC 1918 / RFC 4193), carrier-grade NAT, and unresolved hostnames.
 */
fun isSafePublicUrl(urlString: String): Boolean {
    val uri = catch({ URI(urlString.trim()) }) { null } ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") {
        return false
    }

    val host = uri.host?.lowercase()?.trim() ?: return false
    if (host.isBlank() || host in BLOCKED_HOST_NAMES || BLOCKED_HOST_SUFFIXES.any { host.endsWith(it) }) {
        return false
    }

    val addresses = catch({ InetAddress.getAllByName(host) }) { null } ?: return false
    if (addresses.isEmpty()) {
        return false
    }

    return addresses.all { isPublicIpAddress(it) }
}

private fun isPublicIpAddress(address: InetAddress): Boolean {
    if (address.isLoopbackAddress || address.isAnyLocalAddress) {
        return false
    }
    if (address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) {
        return false
    }

    val rawBytes = address.address
    return when (rawBytes.size) {
        IPV4_BYTE_COUNT -> isPublicIpv4(rawBytes[0].toInt() and BYTE_MASK, rawBytes[1].toInt() and BYTE_MASK)
        IPV6_BYTE_COUNT -> isPublicIpv6(rawBytes)
        else -> false
    }
}

private fun isPublicIpv4(b0: Int, b1: Int): Boolean {
    if (b0 == 0 || b0 == SUBNET_10 || b0 == SUBNET_127) {
        return false
    }
    if (b0 == SUBNET_169 && b1 == SUBNET_254) {
        return false
    }
    if (b0 == SUBNET_172 && b1 in SUBNET_172_MIN..SUBNET_172_MAX) {
        return false
    }
    if (b0 == SUBNET_192 && b1 == SUBNET_168) {
        return false
    }
    if (b0 == SUBNET_100 && b1 in SUBNET_100_MIN..SUBNET_100_MAX) {
        return false
    }
    return true
}

private fun isPublicIpv6(rawBytes: ByteArray): Boolean {
    val b0 = rawBytes[0].toInt() and BYTE_MASK
    if ((b0 and IPV6_ULA_MASK) == IPV6_ULA_PREFIX) {
        return false
    }

    // Check for IPv4-mapped IPv6 (::ffff:x.x.x.x)
    val isMapped = (0 until IPV4_MAPPED_PREFIX_LENGTH).all { rawBytes[it].toInt() == 0 } &&
        (rawBytes[IPV4_MAPPED_BYTE_10].toInt() and BYTE_MASK) == IPV6_MAPPED_BYTE_VALUE &&
        (rawBytes[IPV4_MAPPED_BYTE_11].toInt() and BYTE_MASK) == IPV6_MAPPED_BYTE_VALUE

    if (isMapped) {
        val ipv4B0 = rawBytes[IPV4_MAPPED_OFFSET].toInt() and BYTE_MASK
        val ipv4B1 = rawBytes[IPV4_MAPPED_OFFSET + 1].toInt() and BYTE_MASK
        return isPublicIpv4(ipv4B0, ipv4B1)
    }

    return true
}
