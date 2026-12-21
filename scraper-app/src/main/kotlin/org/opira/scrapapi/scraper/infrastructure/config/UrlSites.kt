package org.opira.scrapapi.scraper.infrastructure.config

import arrow.core.raise.catch
import java.net.URI

private const val SITE_LABELS = 2

/**
 * The site of an address: its host without sub-domains, so `www.gutenberg.org` and `gutenberg.org` are the same site.
 * It is `null` for an address that has no host (not a URL) or whose host is a bare name or an IP address.
 */
internal fun siteOf(address: String): String? {
    val host = catch({ URI(address.trim()).host }) { null }?.lowercase() ?: return null
    val labels = host.split('.')
    val isIpAddress = labels.all { label -> label.isNotEmpty() && label.all(Char::isDigit) }
    return if (labels.size < SITE_LABELS || isIpAddress) null else labels.takeLast(SITE_LABELS).joinToString(".")
}
