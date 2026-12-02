package org.opira.common.ktor.plugins

import io.ktor.server.application.createApplicationPlugin

private const val HSTS_HEADER_VALUE = "max-age=31536000; includeSubDomains"

/**
 * Installs fundamental defensive HTTP security headers on all outgoing responses.
 */
val SecurityHeaders = createApplicationPlugin(name = "SecurityHeaders") {
    onCallRespond { call, _ ->
        call.response.headers.append("X-Content-Type-Options", "nosniff", safeOnly = false)
        call.response.headers.append("X-Frame-Options", "DENY", safeOnly = false)
        call.response.headers.append("Strict-Transport-Security", HSTS_HEADER_VALUE, safeOnly = false)
        call.response.headers.append("Referrer-Policy", "strict-origin-when-cross-origin", safeOnly = false)
    }
}
