package org.opira.common.dtos

import kotlinx.serialization.Serializable


@Serializable
sealed interface BookResponse {
    @Serializable
    data object Success : BookResponse

    @Serializable
    data class Failure(val type: String, val errors: List<String>) : BookResponse
}

/**
 * A stored cover. [path] is served by the stack's own storage (`/storage/v1/object/public/...`), not a full address:
 * it is what the book is registered with as its `cover`.
 */
@Serializable
data class CoverUploadResponse(val path: String)

/**
 * A source whose collected covers this stack copies into its own storage: its setting [name] (`gutenberg`,
 * `open-library`, `google-books`, `books-to-scrape`), the [host] its covers come from, and where it states its
 * [termsUrl].
 */
@Serializable
data class CopiedCoverSource(val name: String, val host: String, val termsUrl: String)

/** The sources whose covers this stack copies; empty when copying is off, as by default. */
@Serializable
data class CopiedCoverSourcesResponse(val sources: List<CopiedCoverSource>)

@Serializable
data class BookInfosRequest(
    val id: String,
    val title: String? = null,
    val cover: String? = null,
    val categories: List<String> = emptyList(),
    val description: String? = null,
    val isbn: String? = null,
    val authors: List<String> = emptyList(),
    val pageCount: Int? = null,
    val publishedYear: Int? = null,
    val previewLink: String? = null,
    val price: Float? = null,
    val publishedDate: String? = null,
    val language: String? = null,
    /** Which of the fields above a catalog (LOOKUP) or a language model (AI) supplied; keys are `title`, `cover`, `description`, `isbn`, `authors`. A field the admin edited is not listed. */
    val fieldOrigins: Map<String, AiFixFieldOrigin> = emptyMap(),
    /** Where each catalog value came from, for example `Google Books (vol1)`, or the model for an AI value. */
    val fieldSources: Map<String, String> = emptyMap(),
)
