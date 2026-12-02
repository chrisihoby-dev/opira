package org.opira.scrapapi.scraper.adapters.outbound.gutendex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One page of `GET /books/` from Gutendex, the JSON API over the Project Gutenberg catalogue. */
@Serializable
data class GutendexPage(
    val count: Int = 0,
    val next: String? = null,
    val results: List<GutendexBook> = emptyList(),
)

@Serializable
data class GutendexBook(
    /** The Project Gutenberg ebook number. */
    val id: Int,
    val title: String? = null,
    val authors: List<GutendexPerson> = emptyList(),
    val summaries: List<String> = emptyList(),
    val subjects: List<String> = emptyList(),
    val bookshelves: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    /** `false` for a book in the public domain in the USA. */
    val copyright: Boolean? = null,
    @SerialName("media_type")
    val mediaType: String? = null,
    /** Download address by MIME type. */
    val formats: Map<String, String> = emptyMap(),
)

/** An author, named `Last, First`. */
@Serializable
data class GutendexPerson(val name: String)
