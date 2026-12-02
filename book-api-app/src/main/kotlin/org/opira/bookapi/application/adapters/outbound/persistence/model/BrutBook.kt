package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock
import kotlin.time.Instant

data class BrutBook(
    val title: String,
    val bookId: String,
    val price: String,
    val cover: String,
    val category: String,
    val detailUrl: String,
    val description: String?,
    val isbn: String?,
    val authors: List<String>? = null,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val downloadLinks: Map<String, String>? = null,
    val collectedBy: String? = null,
    val createdAt: Instant? = Clock.System.now(),
    val updatedAt: Instant? = Clock.System.now(),

    )
