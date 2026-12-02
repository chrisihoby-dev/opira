package org.opira.book.application.usecase.errorFixer

import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.EnrichmentDecision
import org.opira.book.domain.model.book.model.toEnrichmentDecision

/** Answers every question with "no values": the bulk job takes evidence from catalogs only, never from a language model. */
private val NO_MODEL = MissingFieldsFiller { _, _ -> FillerResponse.Suggestion() }

/**
 * Decides what a bulk enrichment does with the stored [book]: the same proposal as the single-record fixer (same
 * catalog lookups, same acceptance rules), with the language model replaced by one that proposes nothing. A value can
 * only come from a catalog record that matches the book.
 */
context(lookup: BookMetadataLookup)
suspend fun decideEnrichment(book: BookToFix): EnrichmentDecision =
    proposeBookFix(book = book, lookup = lookup, fill = NO_MODEL).toEnrichmentDecision()
