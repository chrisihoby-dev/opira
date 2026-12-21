package org.opira.bookapi.application.adapters.inbound.book.service

import arrow.core.raise.catch
import org.opira.book.application.ports.inbound.book.BooksValidationResult.PartialValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.EncounteredExternalError
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.ErroneousBookItem
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.common.dtos.AiFixFieldOrigin
import org.opira.common.dtos.BookInfosRequest
import java.net.URI
import org.opira.common.dtos.BookResponse
import org.opira.common.dtos.BookResponse.Failure
import org.opira.common.dtos.BookResponse.Success

const val VALIDATION_ERROR = "VALIDATION_ERROR"
const val EXTERNAL_ERROR = "EXTERNAL_ERROR"
private const val SOURCE_SCRAP = "SCRAP"
private const val MAX_SOURCE_LENGTH = 200

/**
 * Inbound service for registering books, performing domain validation, and persisting valid records.
 */
class BooksRegistrationService(
    private val booksValidatorSaver: BooksValidationStorageUseCase,
    private val bookErrorsSaver: BookErrorsSaver,
    private val erroneousBookDetailsFetcher: ErroneousBookDetailsFetcher,
) {
    suspend fun registerBook(bookInfosRequest: BookInfosRequest): BookResponse {
        val bookInfo = bookInfosRequest.toBookInfo(erroneousBookDetailsFetcher(bookInfosRequest.id))
        val result = booksValidatorSaver(
            bookInfos = listOf(bookInfo),
            authorsRequired = true,
            bookErrorsSaver = bookErrorsSaver
        )

        return when (result) {
            is ValidationSuccess -> Success
            is PartialValidationSuccess -> {
                val errors = result.errors
                val areExternal = errors.all.all { it is EncounteredExternalError }
                Failure(
                    type = if (areExternal) EXTERNAL_ERROR else VALIDATION_ERROR,
                    errors = errors.all.map { error ->
                        when (error) {
                            is EncounteredExternalError -> {
                                val cause = error.cause
                                if (!cause.isNullOrBlank()) cause else error.message
                            }
                            is DomainBaseBookErrorWithId -> error.message
                            else -> "Unknown error"
                        }
                    }
                )
            }
            is ValidationFailure -> {
                val errors = result.errors
                val areExternal = errors.all.all { it is EncounteredExternalError }
                Failure(
                    type = if (areExternal) EXTERNAL_ERROR else VALIDATION_ERROR,
                    errors = errors.all.map { error ->
                        when (error) {
                            is EncounteredExternalError -> {
                                val cause = error.cause
                                if (!cause.isNullOrBlank()) cause else error.message
                            }
                            is DomainBaseBookErrorWithId -> error.message
                            else -> "Unknown error"
                        }
                    }
                )
            }
        }
    }

    /**
     * The book to register, of the kind it was collected as. Where it comes from (scraped or API), its page and its
     * download links are read from the stored record of [BookInfosRequest.id], never from the request: the client
     * sends the fields an admin edits, and cannot choose the origin. Without a stored record (a manual add), the book
     * is an API book without a page, as before.
     */
    private fun BookInfosRequest.toBookInfo(stored: ErroneousBookItem?): BookInfo {
        val category = if (categories.isNotEmpty()) categories.joinToString(",") else null
        val detailUrl = stored?.detailUrl?.takeIf { it.isNotBlank() }
        return if (stored?.source == SOURCE_SCRAP) {
            BookInfo.ScrapedBookInfo(
                id = id,
                title = title,
                price = price.toString(),
                cover = cover,
                category = category,
                detailUrl = detailUrl,
                description = description,
                isbn = isbn,
                authors = authors,
                publishedDate = publishedDate,
                pageCount = pageCount,
                language = language,
                downloadLinks = stored.downloadLinks.resolvedAgainst(detailUrl),
                provenance = provenance(),
            )
        } else {
            BookInfo.ApiBookInfo(
                id = id,
                title = title,
                price = price.toString(),
                cover = cover,
                category = category,
                detailUrl = detailUrl,
                description = description,
                isbn = isbn,
                authors = authors,
                publishedDate = publishedDate,
                pageCount = pageCount,
                language = language,
                previewLink = previewLink,
                downloadLinks = stored?.downloadLinks.resolvedAgainst(detailUrl),
                provenance = provenance(),
            )
        }
    }

    /**
     * Where the admin says catalog or model values came from. Only fields that carry a value are kept, an unknown key
     * is ignored, and a source text is cut to a sane length. The endpoint is for admins only, so their word is taken
     * as their intent: a field they edited is simply not listed, and is stored as written by a person.
     */
    private fun BookInfosRequest.provenance(): Map<MissingField, FieldProvenance> = fieldOrigins.mapNotNull { (key, origin) ->
        val field = MissingField.fromKey(key)
        if (field == null || !hasValueFor(field)) {
            null
        } else {
            field to FieldProvenance(origin.toDomain(), fieldSources[key]?.trim()?.take(MAX_SOURCE_LENGTH)?.takeIf { it.isNotEmpty() })
        }
    }.toMap()

    private fun BookInfosRequest.hasValueFor(field: MissingField): Boolean = when (field) {
        MissingField.TITLE -> !title.isNullOrBlank()
        MissingField.COVER -> !cover.isNullOrBlank()
        MissingField.DESCRIPTION -> !description.isNullOrBlank()
        MissingField.ISBN -> !isbn.isNullOrBlank()
        MissingField.AUTHORS -> authors.any { it.isNotBlank() }
    }

    private fun AiFixFieldOrigin.toDomain(): FieldOrigin = when (this) {
        AiFixFieldOrigin.LOOKUP -> FieldOrigin.LOOKUP
        AiFixFieldOrigin.AI -> FieldOrigin.AI
    }

    /**
     * Records stored by an older parser hold relative download links (`/ebooks/1.epub`). A link is resolved against the
     * page it was found on, which makes it absolute. A link that stays invalid (another scheme, an unparsable text)
     * is kept as it is, so validation still rejects it.
     */
    private fun Map<String, String>?.resolvedAgainst(pageUrl: String?): Map<String, String>? {
        val base = pageUrl?.takeIf { it.isNotBlank() }?.let { catch({ URI(it) }) { null } }
        return if (this == null || base == null) this else mapValues { (_, link) -> base.resolveOrKeep(link) }
    }

    private fun URI.resolveOrKeep(link: String): String =
        if (link.isBlank()) link else catch({ resolve(link.trim()).toString() }) { link }
}
