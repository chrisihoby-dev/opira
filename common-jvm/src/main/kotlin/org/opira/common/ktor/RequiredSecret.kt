package org.opira.common.ktor

import io.ktor.server.config.ApplicationConfig
import io.ktor.server.config.ApplicationConfigurationException

/**
 * The secret at [path], for a secret that checks incoming requests (a token signing key, a webhook secret).
 *
 * It has no default, in the config or here: when [variable] is not set, or is blank, the app refuses to start and says
 * which variable to set. A default would let anyone who reads the repository sign a token or a webhook call.
 */
fun ApplicationConfig.requiredSecret(path: String, variable: String): String =
    propertyOrNull(path)?.getString()?.takeIf { it.isNotBlank() }
        ?: throw ApplicationConfigurationException(
            "$path is not set: set $variable. The app does not start without it.",
            null,
        )
