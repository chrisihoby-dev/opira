package org.opira.scrapapi.scraper.infrastructure.config

private const val BUILD_SHA_VARIABLE = "BUILD_GIT_SHA"
private const val BUILD_DIRTY_VARIABLE = "BUILD_GIT_DIRTY"
private const val UNKNOWN_BUILD = "unknown"

/**
 * The build identity baked into the container image (`BUILD_GIT_SHA`, with `BUILD_GIT_DIRTY=true` marking uncommitted
 * changes), or `null` when running outside such an image.
 */
internal fun resolveBuildIdentity(environment: (String) -> String? = System::getenv): String? {
    val sha = environment(BUILD_SHA_VARIABLE)?.trim()?.takeIf { it.isNotEmpty() && it != UNKNOWN_BUILD } ?: return null
    return if (environment(BUILD_DIRTY_VARIABLE)?.trim().equals("true", ignoreCase = true)) "$sha (dirty)" else sha
}
