package org.opira.bookapi.application.adapters.outbound.persistence.model

import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId

/**
 * A lightweight projection of a Book document, used exclusively for retrieving
 * summary data efficiently without loading heavy fields (like descriptions) into memory.
 */
data class BookSummaryDb(
    @BsonId val id: ObjectId,
    val title: String,
    val cover: String,
    val categories: List<String>,
    val isbn: String?,
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val source: String,
    val downloadLinks: Map<String, String>? = null,
    val language: String? = null,
    val originalCover: String? = null,
)
