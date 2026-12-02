package org.opira.common.utils

import kotlinx.serialization.json.Json


/**
 * Shared Kotlinx Serialization Json configuration for outbound HTTP clients used by this module.
 */
val jsonConfig = Json {
    encodeDefaults = true
    prettyPrint = true
    isLenient = false
    ignoreUnknownKeys = true
    explicitNulls = false
}
