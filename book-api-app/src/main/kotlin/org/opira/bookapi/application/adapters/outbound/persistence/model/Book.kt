package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock
import kotlin.time.Instant
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId

data class Book(
    @BsonId val id: ObjectId = ObjectId.get(),
    val title: String,
    val price: Float?,
    val cover: String,
    /** The source's own cover link when [cover] is a copy on the stack's storage; absent otherwise. */
    val originalCover: String? = null,
    val categories: List<String>,
    val description: String?,
    val isbn: String?,
    val createdAt: Instant? = Clock.System.now(),
    val updatedAt: Instant? = Clock.System.now(),
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val previewLink: String? = null,
    val detailUrl: String? = null,
    val downloadLinks: Map<String, String>? = null,
    val source: String = "SCRAP",
    /** For the fields a catalog or a language model supplied: `description` to `AI` or `LOOKUP`. Absent for a book written by a person. */
    val fieldOrigins: Map<String, String>? = null,
    /** Where those values came from, for example `Google Books (vol1)` or `AI (model id)`. Never sent to the public API. */
    val fieldSources: Map<String, String>? = null,
)
