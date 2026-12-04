package org.opira.book.domain.model.book.model

import org.opira.book.domain.model.book.entity.isAcceptedCover

/**
 * The mandatory book fields a fixer may be asked to fill. This is a closed set defined in code: nothing a client
 * sends can add to it (see [missingFields]).
 */
enum class MissingField {
    TITLE, COVER, DESCRIPTION, ISBN, AUTHORS;

    /** The name of the field in the API (`title`, `cover`, `description`, `isbn`, `authors`). */
    val key: String get() = name.lowercase()

    companion object {
        /** The field with this API name, or `null` when there is none. */
        fun fromKey(key: String): MissingField? = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

/**
 * Where a proposed value comes from, so the reviewing admin knows how much to trust it.
 *
 * - [LOOKUP]: copied from a catalog record (our own catalog, Open Library, Google Books).
 * - [AI]: written by a language model. A model can be wrong or invent text, so these values always need review.
 *
 * Values that were already on the stored book are not listed: they are unchanged.
 */
enum class FieldOrigin { LOOKUP, AI }

/**
 * Provenance of one proposed value.
 *
 * @property source readable origin for the reviewer, for example `Google Books (volume abc)`, with a note when the
 * value is specific to another edition. `null` for a value written by a model.
 */
data class FieldProvenance(val origin: FieldOrigin, val source: String? = null)

/** Why no proposal could be made. */
enum class NoProposalReason {
    /** The stored record passes the presence checks: there is nothing to fix. */
    NOTHING_MISSING,

    /** The record has neither a title nor a valid ISBN, so there is nothing to search or ask about. */
    INSUFFICIENT_DATA,

    /** Every missing field is one no source can fill yet (see the warnings). */
    NOT_FIXABLE,

    /** The source answered, but none of its values passed verification. */
    NO_USABLE_SUGGESTION,
}

/**
 * A reviewable set of fixes for a book. It is a proposal: nothing is stored until a human saves it.
 *
 * @property book the stored book with the verified values applied.
 * @property filled the fields this proposal changed, with where each value came from.
 * @property stillMissing mandatory fields that are still missing after the proposal.
 * @property warnings human-readable notes: values that were rejected, or fields that are not attempted and why.
 * @property degraded true when a source was unavailable or the AI step failed, so a retry could find more. A degraded
 * proposal is never cached.
 */
data class FixProposal(
    val book: FixedBook,
    val filled: Map<MissingField, FieldProvenance>,
    val stillMissing: Set<MissingField>,
    val warnings: List<String> = emptyList(),
    val degraded: Boolean = false,
)

/**
 * Outcome of asking for a fix proposal.
 */
sealed interface BookFixResponse {
    /** At least one field has a verified value. Other fields may remain missing ([FixProposal.stillMissing]). */
    data class Success(val proposal: FixProposal) : BookFixResponse

    /** No field could be proposed. */
    data class NoProposal(
        val reason: NoProposalReason,
        val stillMissing: Set<MissingField>,
        val warnings: List<String> = emptyList(),
        val degraded: Boolean = false,
    ) : BookFixResponse

    /**
     * The source of suggestions failed (network, provider error, timeout).
     *
     * @property failureType short code for programmatic handling.
     * @property failureMessage description suitable for diagnostics.
     */
    data class ExternalFailure(val failureType: String, val failureMessage: String) : BookFixResponse

    /**
     * The caller is over a usage limit, so nothing was looked up and no model was called.
     *
     * @property retryAfterSeconds how long to wait before the limit lets another request through.
     */
    data class QuotaExceeded(val limit: QuotaLimit, val retryAfterSeconds: Long) : BookFixResponse
}

/**
 * The stored state of a book that needs fixing. It is always read from the database, never taken from the client.
 *
 * @property detailUrl the record's own source page, when it has one.
 */
data class BookToFix(
    val id: String,
    val title: String? = null,
    val cover: String? = null,
    val categories: List<String> = emptyList(),
    val description: String? = null,
    val isbn: String? = null,
    val authors: List<String> = emptyList(),
    val pageCount: Int? = null,
    val language: String? = null,
    val publishedDate: String? = null,
    val detailUrl: String? = null,
)

/**
 * The stored erroneous record as the fixer sees it. A page that could not be read (an infrastructure error) is known
 * by its address only, so it has nothing to fix by.
 */
fun ErroneousBookItem.toBookToFix(): BookToFix = when (this) {
    is ValidationFailedItem -> BookToFix(
        id = id,
        title = title,
        cover = cover,
        categories = categories,
        description = description,
        isbn = isbn,
        authors = authors,
        pageCount = pageCount,
        language = language,
        publishedDate = publishedDate,
        detailUrl = detailUrl,
    )
    is PageParsingErrorItem -> BookToFix(
        id = id,
        title = title,
        cover = cover,
        categories = categories,
        description = description,
        isbn = isbn,
        authors = authors,
        pageCount = pageCount,
        language = language,
        publishedDate = publishedDate,
        detailUrl = detailUrl,
    )
    is InfrastructureErrorItem -> BookToFix(id = id, detailUrl = detailUrl)
}

/** A book after fixes were applied. Fields that were not changed hold their stored values. */
data class FixedBook(
    val id: String,
    val title: String? = null,
    val cover: String? = null,
    val categories: List<String> = emptyList(),
    val description: String? = null,
    val isbn: String? = null,
    val authors: List<String> = emptyList(),
    val pageCount: Int? = null,
    val language: String? = null,
    val publishedDate: String? = null,
)

/**
 * Re-checks the stored record against the same presence rules as ingestion
 * (`createBookEntityFromCollectedBook`) and returns the mandatory fields that fail them.
 */
fun BookToFix.missingFields(): Set<MissingField> = buildSet {
    if (title.isNullOrBlank()) add(MissingField.TITLE)
    if (cover.isNullOrBlank() || !cover.isAcceptedCover()) add(MissingField.COVER)
    if (description.isNullOrBlank()) add(MissingField.DESCRIPTION)
    if (isbn.isNullOrBlank()) add(MissingField.ISBN)
    if (authors.none { it.isNotBlank() }) add(MissingField.AUTHORS)
}

/** True when there is something to search or ask about: a title, or an ISBN that passes the checksum. */
fun BookToFix.hasIdentifyingData(): Boolean = !title.isNullOrBlank() || isbn?.toValidIsbnOrNull() != null

/**
 * True for a record taken from Project Gutenberg, recognized by the host of its own detail page.
 * Many of those works are anonymous, so a missing author there is often correct rather than an error.
 */
fun BookToFix.isProjectGutenbergRecord(): Boolean {
    val host = detailUrl
        ?.substringAfter("://", missingDelimiterValue = "")
        ?.substringBefore('/')
        ?.substringBefore(':')
        ?.lowercase()
        .orEmpty()
    return host == GUTENBERG_HOST || host.endsWith(".$GUTENBERG_HOST")
}

private const val GUTENBERG_HOST = "gutenberg.org"

internal fun BookToFix.toFixedBook() = FixedBook(
    id = id,
    title = title,
    cover = cover,
    categories = categories,
    description = description,
    isbn = isbn,
    authors = authors,
    pageCount = pageCount,
    language = language,
    publishedDate = publishedDate,
)

/** The fixed book as input for the next step, so values already found can serve as evidence for the rest. */
internal fun FixedBook.toBookToFix(detailUrl: String?) = BookToFix(
    id = id,
    title = title,
    cover = cover,
    categories = categories,
    description = description,
    isbn = isbn,
    authors = authors,
    pageCount = pageCount,
    language = language,
    publishedDate = publishedDate,
    detailUrl = detailUrl,
)

/** What lookup sources may search with: only a checksum-valid ISBN, and an author only when the record has one. */
internal fun BookToFix.toLookupQuery() = LookupQuery(
    sourceId = id,
    isbn = isbn?.toValidIsbnOrNull(),
    title = title?.trim()?.takeIf { it.isNotEmpty() },
    firstAuthor = authors.firstOrNull { it.isNotBlank() }?.trim(),
)

/** The usage limit a request ran into. */
enum class QuotaLimit {
    /** One admin sent too many requests in the current minute. */
    PER_ADMIN_PER_MINUTE,

    /** All admins together used the day's allowance (it protects the model spend and the catalog quotas). */
    GLOBAL_PER_DAY,
}

/**
 * Canonical text of the stored record, used as the cache key of a proposal. Any edit to a field the proposal depends
 * on changes it, so a changed record never gets an old proposal.
 */
fun BookToFix.cacheKey(): String = listOf(
    id, title.orEmpty(), cover.orEmpty(), description.orEmpty(), isbn.orEmpty(),
    authors.joinToString(FIELD_SEPARATOR), detailUrl.orEmpty(),
).joinToString(RECORD_SEPARATOR)

private const val RECORD_SEPARATOR = "\u001e"
private const val FIELD_SEPARATOR = "\u001f"
