package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock
import kotlin.time.Instant
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId

enum class BookSource {
    API,
    SCRAP,
}

enum class BookFailureType {
    VALIDATION,
    ACCESS_REFUSED,
    PAGE_PARSING_ERROR,
    SOURCE_UNAVAILABLE,
    GENERIC_EXTERNAL,
}

data class BookFailureDetail(
    val type: BookFailureType,
    val message: String,
)

/**
 * Represents a recorded failure that occurred during book ingestion or processing.
 *
 * @property id The unique ObjectId in MongoDB.
 * @property bookId The identifier of the book (if the failure could be linked to a known book).
 * @property url The URL being processed (if the failure occurred before book attributes could be extracted).
 * @property errors A list of detailed errors associated with this failure.
 * @property source The origin of the book ingestion.
 * @property createdAt Timestamp when the failure occurred.
 */
data class BookFailure(
    @BsonId val id: ObjectId = ObjectId.get(),
    val bookId: String? = null,
    val url: String? = null,
    val errors: List<BookFailureDetail>,
    val source: BookSource = BookSource.SCRAP,
    val createdAt: Instant? = Clock.System.now(),
)
