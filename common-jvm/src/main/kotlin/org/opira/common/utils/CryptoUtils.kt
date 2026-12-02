package org.opira.common.utils

import java.security.MessageDigest

/**
 * Computes the SHA-256 hex string representation of the given input.
 */
fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val hashBytes = digest.digest(input.toByteArray(Charsets.UTF_8))
    return hashBytes.joinToString("") { "%02x".format(it) }
}

/**
 * Performs a constant-time equality check between two nullable strings to mitigate timing attacks.
 */
fun constantTimeEquals(a: String?, b: String?): Boolean {
    if (a == null || b == null) {
        return false
    }
    return MessageDigest.isEqual(
        a.toByteArray(Charsets.UTF_8),
        b.toByteArray(Charsets.UTF_8)
    )
}
