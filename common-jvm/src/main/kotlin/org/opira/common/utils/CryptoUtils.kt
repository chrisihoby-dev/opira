package org.opira.common.utils

import java.security.MessageDigest

/**
 * Computes the SHA-256 hex string representation of the given input.
 */
fun sha256Hex(input: String): String = sha256Hex(input.toByteArray(Charsets.UTF_8))

/**
 * Computes the SHA-256 of [bytes] as 64 lowercase hex characters (used, for example, to name a stored file by its
 * content).
 */
fun sha256Hex(bytes: ByteArray): String {
    val hashBytes = MessageDigest.getInstance("SHA-256").digest(bytes)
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
