package org.opira.book.application.usecase.errorFixer

import org.opira.book.domain.model.book.entity.isValidHttpUrl
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.languagesCompatible
import org.opira.book.domain.model.book.model.toIsbn13OrNull
import org.opira.book.domain.model.book.model.toValidIsbnOrNull

private const val MIN_TITLE_PREFIX_LENGTH = 8
private val YEAR = Regex("""\d{4}""")
private val WHITESPACE = Regex("""\s+""")

/** Text that sellers and scrapers put in place of a description. Copying it would hide that there is none. */
private val BOILERPLATE_DESCRIPTIONS = listOf(
    "automatically generated summary",
    "this is a new release of the original",
    "products purchased from third party sellers",
    "this is a reproduction of a book published before",
    "this book is a reproduction",
    "selected by scholars as being culturally important",
)

/** How sure we are that a candidate is the same book. The declaration order is the order of trust. */
internal enum class MatchKind {
    /** Found through the id the book itself was collected under: the same work. */
    SOURCE_ID,

    /** Same ISBN: the same edition. */
    ISBN,

    /** Same title and same first author, nothing more: possibly another edition. */
    TITLE_AUTHOR,
}

internal data class AcceptedCandidate(val candidate: BookCandidate, val kind: MatchKind)

/** A value taken from a candidate: where it came from, and how to apply it to the book. */
internal class EvidenceValue(val provenance: FieldProvenance, val apply: (FixedBook) -> FixedBook)

/**
 * Keeps the candidates that describe this book, most trusted first (by [MatchKind], then by source priority).
 *
 * Nothing is accepted on a title alone, and a candidate in another language is never accepted (its description
 * and cover would be in the wrong language).
 */
internal fun BookToFix.acceptedCandidates(candidates: List<BookCandidate>): List<AcceptedCandidate> =
    candidates
        .mapNotNull { candidate -> matchKind(candidate)?.let { AcceptedCandidate(candidate, it) } }
        .sortedWith(compareBy({ it.kind }, { it.candidate.source }))

private fun BookToFix.matchKind(candidate: BookCandidate): MatchKind? {
    if (!languagesCompatible(language, candidate.language)) return null
    val ownIsbn = isbn?.toIsbn13OrNull()
    return when {
        candidate.matchedBySourceId -> MatchKind.SOURCE_ID
        ownIsbn != null && candidate.isbn?.toIsbn13OrNull() == ownIsbn -> MatchKind.ISBN
        sameTitleAndFirstAuthor(candidate) -> MatchKind.TITLE_AUTHOR
        else -> null
    }
}

private fun BookToFix.sameTitleAndFirstAuthor(candidate: BookCandidate): Boolean {
    val ownTitle = title?.normalizedTitle().orEmpty()
    val theirTitle = candidate.title?.normalizedTitle().orEmpty()
    if (ownTitle.isEmpty() || theirTitle.isEmpty()) return false
    val shorter = minOf(ownTitle.length, theirTitle.length)
    val sameTitle = ownTitle == theirTitle ||
        (shorter >= MIN_TITLE_PREFIX_LENGTH && (ownTitle.startsWith(theirTitle) || theirTitle.startsWith(ownTitle)))
    val firstAuthor = authors.firstOrNull { it.isNotBlank() } ?: return false
    return sameTitle && candidate.authors.any { authorsMatch(firstAuthor, it) }
}

internal fun String.normalizedTitle(): String =
    lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(WHITESPACE, " ")

/** Same surname, and the same first initial when both names have a given name. Handles "Last, First" and "First Last". */
private fun authorsMatch(a: String, b: String): Boolean {
    val (givenA, surnameA) = a.splitName()
    val (givenB, surnameB) = b.splitName()
    if (surnameA.isEmpty() || surnameA != surnameB) return false
    return givenA.isEmpty() || givenB.isEmpty() || givenA.first() == givenB.first()
}

private fun String.splitName(): Pair<String, String> {
    fun String.letters() = lowercase().filter { it.isLetter() || it == ' ' }.trim()
    return if (',' in this) {
        substringAfter(',').letters() to substringBefore(',').letters()
    } else {
        val tokens = letters().split(' ').filter { it.isNotEmpty() }
        tokens.dropLast(1).joinToString(" ") to tokens.lastOrNull().orEmpty()
    }
}

private fun String?.publicationYear(): String? = this?.let { YEAR.find(it)?.value }

/**
 * Picks, for each field in [fields], the best verified value among the accepted candidates.
 *
 * - The title and authors are only copied from a same-ISBN candidate: with a title match they would be circular.
 * - An ISBN or a cover is specific to an edition. From a candidate matched only by title and author it is copied only
 *   when both publication years are known and equal, and only when the candidates that qualify agree.
 * - Descriptions that are known boilerplate are skipped.
 */
internal fun BookToFix.evidenceFor(
    fields: Set<MissingField>,
    accepted: List<AcceptedCandidate>,
): Map<MissingField, EvidenceValue> = buildMap {
    for (field in fields.sortedBy { it.ordinal }) {
        val found: Pair<AcceptedCandidate, (FixedBook) -> FixedBook>? = when (field) {
            MissingField.TITLE -> firstValue(accepted, MatchKind.ISBN) { it.title.cleaned() }
                ?.let { (entry, value) -> entry to { book -> book.copy(title = value) } }
            MissingField.DESCRIPTION -> firstValue(accepted) { it.description.cleaned()?.takeUnless(::isBoilerplate) }
                ?.let { (entry, value) -> entry to { book -> book.copy(description = value) } }
            MissingField.AUTHORS -> firstValue(accepted, MatchKind.ISBN) { it.authors.mapNotNull { name -> name.cleaned() }.ifEmpty { null } }
                ?.let { (entry, value) -> entry to { book -> book.copy(authors = value) } }
            MissingField.ISBN -> editionValue(accepted) { it.isbn?.toValidIsbnOrNull() }
                ?.let { (entry, value) -> entry to { book -> book.copy(isbn = value) } }
            MissingField.COVER -> editionValue(accepted) { it.cover.cleaned()?.takeIf(String::isValidHttpUrl) }
                ?.let { (entry, value) -> entry to { book -> book.copy(cover = value) } }
        }
        if (found != null) {
            put(field, EvidenceValue(FieldProvenance(FieldOrigin.LOOKUP, found.first.describe()), found.second))
        }
    }
}

private fun <T : Any> firstValue(
    accepted: List<AcceptedCandidate>,
    onlyKind: MatchKind? = null,
    read: (BookCandidate) -> T?,
): Pair<AcceptedCandidate, T>? = accepted
    .filter { onlyKind == null || it.kind == onlyKind }
    .firstNotNullOfOrNull { entry -> read(entry.candidate)?.let { entry to it } }

/** Edition-specific field (ISBN, cover): see [evidenceFor] for the rules. */
private fun <T : Any> BookToFix.editionValue(
    accepted: List<AcceptedCandidate>,
    read: (BookCandidate) -> T?,
): Pair<AcceptedCandidate, T>? {
    val ownYear = publishedDate.publicationYear()
    val usable = accepted.mapNotNull { entry ->
        val value = read(entry.candidate) ?: return@mapNotNull null
        val sameEdition = entry.kind != MatchKind.TITLE_AUTHOR ||
            (ownYear != null && ownYear == entry.candidate.publishedDate.publicationYear())
        if (sameEdition) entry to value else null
    }
    val best = usable.firstOrNull() ?: return null
    if (best.first.kind == MatchKind.TITLE_AUTHOR && usable.map { it.second }.distinct().size > 1) return null
    return best
}

private fun AcceptedCandidate.describe(): String {
    val base = "${candidate.source.label} (${candidate.reference})"
    return when (kind) {
        MatchKind.ISBN -> base
        MatchKind.SOURCE_ID -> "$base, edition published ${candidate.publishedDate.publicationYear() ?: "in an unknown year"}"
        MatchKind.TITLE_AUTHOR -> "$base, matched by title and author"
    }
}

private fun isBoilerplate(description: String): Boolean {
    val lower = description.lowercase()
    return BOILERPLATE_DESCRIPTIONS.any { it in lower }
}

private fun String?.cleaned(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
