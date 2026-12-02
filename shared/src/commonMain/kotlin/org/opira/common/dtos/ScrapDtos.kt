package org.opira.common.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Prefix of [CollectedBookDto.Error.errorMessage] for a page the source refused or deferred (for example HTTP 403 or an
 * open circuit breaker). The scraper writes it and the book API recognizes it, so such a page is recorded as an access
 * refusal (retried later) rather than as a page error.
 */
const val ACCESS_REFUSED_ERROR_PREFIX = "Access refused: "

@Serializable
sealed interface CollectedBookDto {
    val id: String
    val collectedBy: String?
    val isError: Boolean
    val errorMessage: String?

    @Serializable
    @SerialName("scrapedBook")
    data class ScrapedBook(
        override val id: String,
        override val collectedBy: String? = null,
        val title: String? = null,
        val price: String? = null,
        val cover: String? = null,
        val category: String? = null,
        val detailUrl: String? = null,
        val description: String? = null,
        val isbn: String? = null,
        val authors: List<String>? = null,
        val publishedDate: String? = null,
        val pageCount: Int? = null,
        val language: String? = null,
        val downloadLinks: Map<String, String>? = null,
        override val isError: Boolean = false,
        override val errorMessage: String? = null,
    ) : CollectedBookDto

    @Serializable
    @SerialName("apiBook")
    data class ApiBook(
        override val id: String,
        override val collectedBy: String? = null,
        val title: String? = null,
        val price: String? = null,
        val cover: String? = null,
        val category: String? = null,
        val detailUrl: String? = null,
        val description: String? = null,
        val isbn: String? = null,
        val authors: List<String>? = null,
        val publishedDate: String? = null,
        val pageCount: Int? = null,
        val language: String? = null,
        val previewLink: String? = null,
        val downloadLinks: Map<String, String>? = null,
        /** Origin (`AI`, `LOOKUP`) of the fields the source did not take from the book itself, by field name. */
        val fieldOrigins: Map<String, String>? = null,
        /** Readable source of those fields, by field name. */
        val fieldSources: Map<String, String>? = null,
        override val isError: Boolean = false,
        override val errorMessage: String? = null,
    ) : CollectedBookDto

    @Serializable
    @SerialName("error")
    data class Error(
        override val id: String,
        override val collectedBy: String? = null,
        val detailUrl: String? = null,
        override val isError: Boolean = true,
        override val errorMessage: String? = null,
    ) : CollectedBookDto
}

@Serializable
data class IntegrationProcessReport(
    val bookProcessedCount: Int = 0,
    val bookProcessSuccessCount: Int = 0,
    val bookProcessFailureCount: Int = 0,
    val externalErrorsCount: Int = 0,
)

