package org.opira.book.evaluation

import kotlinx.serialization.Serializable
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.toIsbn13OrNull

/** How a proposed value compares with the truth, where the truth is known. */
@Serializable
enum class Verdict { CORRECT, DIFFERENT, UNCHECKED, COVER_OK, COVER_BROKEN }

@Serializable
data class FieldOutcome(
    val field: String,
    val origin: String,
    val source: String?,
    val value: String,
    val verdict: Verdict,
)

@Serializable
data class EntryOutcome(
    val index: Int,
    val set: String,
    val scenario: String,
    val title: String?,
    val kind: String,
    val reason: String? = null,
    val message: String? = null,
    val fields: List<FieldOutcome> = emptyList(),
    val stillMissing: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val latencyMs: Long = 0,
)

private val NON_ALPHANUMERIC = Regex("""[^a-z0-9]+""")
private const val MIN_TITLE_PREFIX = 8

private fun String.normalized() = lowercase().replace(NON_ALPHANUMERIC, " ").trim()

private fun surname(name: String): String {
    val tokens = name.normalized().split(' ').filter { it.isNotEmpty() }
    return if (',' in name) name.substringBefore(',').normalized() else tokens.lastOrNull().orEmpty()
}

/** Grades one proposed value against the truth. Descriptions and covers have no automatic truth. */
internal fun judge(field: MissingField, book: FixedBook, truth: GoldenTruth?): Verdict {
    if (truth == null) return Verdict.UNCHECKED
    return when (field) {
        MissingField.ISBN -> verdict(book.isbn?.toIsbn13OrNull().let { it != null && it == truth.isbn.toIsbn13OrNull() })
        MissingField.TITLE -> verdict(sameTitle(book.title.orEmpty(), truth.title))
        MissingField.AUTHORS -> verdict(hasFirstAuthor(book.authors, truth.authors))
        MissingField.DESCRIPTION, MissingField.COVER -> Verdict.UNCHECKED
    }
}

private fun verdict(matches: Boolean) = if (matches) Verdict.CORRECT else Verdict.DIFFERENT

private fun sameTitle(proposed: String, real: String): Boolean {
    val own = proposed.normalized()
    val wanted = real.normalized()
    val prefix = own.length >= MIN_TITLE_PREFIX && wanted.length >= MIN_TITLE_PREFIX &&
        (wanted.startsWith(own) || own.startsWith(wanted))
    return own == wanted || prefix
}

private fun hasFirstAuthor(proposed: List<String>, real: List<String>): Boolean {
    val wanted = real.firstOrNull()?.let(::surname).orEmpty()
    return wanted.isNotEmpty() && proposed.any { surname(it) == wanted }
}

internal fun fieldValue(field: MissingField, book: FixedBook): String = when (field) {
    MissingField.TITLE -> book.title.orEmpty()
    MissingField.COVER -> book.cover.orEmpty()
    MissingField.DESCRIPTION -> book.description.orEmpty()
    MissingField.ISBN -> book.isbn.orEmpty()
    MissingField.AUTHORS -> book.authors.joinToString("; ")
}

internal fun BookFixResponse.kindName(): String = when (this) {
    is BookFixResponse.Success -> "proposal"
    is BookFixResponse.NoProposal -> "no-proposal"
    is BookFixResponse.ExternalFailure -> "external-failure"
    is BookFixResponse.QuotaExceeded -> "quota-exceeded"
}
