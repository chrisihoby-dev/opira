package org.opira.bookapi.infrastructure.config

import org.opira.book.domain.model.book.model.CoverSource
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("org.opira.bookapi.CoverCopy")

/**
 * Says at startup which sources' covers this stack copies: one warning per switched-on source, with the link to its
 * terms, since whoever runs the stack answers for them; one information line when copying is off.
 */
fun logCoverCopySources(sources: Set<CoverSource>) {
    if (sources.isEmpty()) {
        logger.info("Cover copying is off: collected covers keep their source's link (COVER_COPY_SOURCES).")
        return
    }
    sources.sortedBy { it.ordinal }.forEach { source ->
        logger.warn(
            "Covers from {} ({}) are copied into this stack's storage (COVER_COPY_SOURCES). Whoever runs this stack " +
                "answers for the source's terms: {}",
            source.settingName,
            source.host,
            source.termsUrl,
        )
    }
}
