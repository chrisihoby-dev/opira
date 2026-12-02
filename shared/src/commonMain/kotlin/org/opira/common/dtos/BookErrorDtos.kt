package org.opira.common.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable


/**
 * Asks for a fix proposal for one erroneous book.
 *
 * Only [id] is used. The server re-checks the stored record to decide what is missing, so [errors] is ignored
 * (it is kept so older clients that still send it keep working).
 */
@Serializable
data class BookErrorRequest(
    val id: String,
    val errors: List<String> = emptyList(),
)

@Serializable
data class AiFixedBook(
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

/** Where a proposed value comes from. [AI] values were written by a language model and always need review. */
@Serializable
enum class AiFixFieldOrigin { LOOKUP, AI }

@Serializable
sealed class AiFixResponse {
    /**
     * A reviewable proposal (nothing is stored). The new fields are optional, so an older client keeps working.
     *
     * @property fixedBook the stored book with the proposed values applied.
     * @property fieldOrigins the fields this proposal changed, keyed by [AiFixedBook] property name
     * (`title`, `cover`, `description`, `isbn`, `authors`). Any other field is unchanged.
     * @property fieldSources where each value found in a catalog came from, for example `Google Books (volume abc)`,
     * with a note when it is specific to another edition. Absent for values written by an AI.
     * @property stillMissing mandatory fields (same names, plus `cover`) that are still missing.
     * @property warnings notes for the reviewer: rejected values, and fields that are deliberately not proposed.
     */
    @Serializable
    @SerialName("AiFixSuccessResponse")
    data class AiFixSuccessResponse(
        val fixedBook: AiFixedBook,
        val fieldOrigins: Map<String, AiFixFieldOrigin> = emptyMap(),
        val fieldSources: Map<String, String> = emptyMap(),
        val stillMissing: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
    ) : AiFixResponse()

    @Serializable
    @SerialName("AiFixFailureResponse")
    data class AiFixFailureResponse(
        val failureType: String,
        val error: String,
        val retryAfterSeconds: Long? = null,
    ) : AiFixResponse()
}
