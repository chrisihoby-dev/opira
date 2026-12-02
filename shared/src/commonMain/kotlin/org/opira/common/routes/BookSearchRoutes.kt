package org.opira.common.routes

import io.ktor.resources.Resource

/**
 * Type-safe Ktor resources describing book search endpoints.
 *
 * Base path: `/search`
 */
@Resource("/search")
class BookSearchRouting {
    /**
     * Lists valid books.
     *
     * GET `/search/books`
     *
     * @param searchTerm optional free text to match on title, description, authors, categories and ISBN (at most 200
     * characters)
     * @param page zero-based page index
     * @param pageSize number of items per page (1 to 100)
     * @param source optional `SCRAP` or `API`
     * @param language repeatable, a language as a code or an English name (`en`, `eng`, `English`): keep the books in
     * any of them
     * @param category repeatable, a category (its heading is used): keep the books in any of them
     * @param author repeatable, an author's exact name: keep the books by any of them
     * @param yearFrom first publication year kept (1 to 9999)
     * @param yearTo last publication year kept
     * @param afterId when listing without a search term: the `nextCursor` of the previous page, to continue after it
     * @param facets true to also answer the counts that narrow the search (languages, decades, categories, authors)
     */
    @Resource("/books")
    @Suppress("unused")
    data class Books(
        val parent: BookSearchRouting = BookSearchRouting(),
        val searchTerm: String? = null,
        val page: Int = 0,
        val pageSize: Int = 10,
        val source: String? = null,
        val language: List<String> = emptyList(),
        val category: List<String> = emptyList(),
        val author: List<String> = emptyList(),
        val yearFrom: Int? = null,
        val yearTo: Int? = null,
        val afterId: String? = null,
        val facets: Boolean = false,
    )

    /**
     * Lists books flagged with errors.
     *
     * GET `/search/erroneous-books`
     *
     * @param searchTerm optional free text to match on title/description
     * @param page zero-based page index
     * @param pageSize number of items per page
     * @param source optional `SCRAP` or `API`
     * @param missing repeatable, one of `title`, `cover`, `description`, `isbn`, `authors`: keep the records that have
     * all of these problems (the field is missing)
     * @param present repeatable, same names: keep the records that do not have these problems (the field is there)
     * @param afterId optional id of a listed record: start after it (the next records), instead of at the beginning
     */
    @Resource("/erroneous-books")
    @Suppress("unused")
    data class ErroneousBooks(
        val parent: BookSearchRouting = BookSearchRouting(),
        val searchTerm: String? = null,
        val page: Int = 0,
        val pageSize: Int = 10,
        val source: String? = null,
        val missing: List<String> = emptyList(),
        val present: List<String> = emptyList(),
        val afterId: String? = null,
    )
}

/**
 * Gets detailed book information.
 *
 * GET `/books/{id}`
 *
 * @param id the ID or ISBN of the book
 */
@Resource("/books/{id}")
class BookDetail(val id: String)

/**
 * Gets detailed erroneous book information.
 *
 * GET `/books/erroneous/{id}`
 *
 * @param id the ID of the erroneous book
 */
@Resource("/books/erroneous/{id}")
class ErroneousBookDetail(val id: String)
