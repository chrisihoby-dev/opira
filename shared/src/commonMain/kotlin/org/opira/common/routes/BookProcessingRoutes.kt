package org.opira.common.routes

import io.ktor.resources.Resource


/**
 * Type-safe Ktor resources for endpoints that trigger book processing workflows.
 *
 * Base path: `/process`
 */
@Resource("/process")
class BookProcessing {
    /**
     * Starts general processing for books.
     *
     * POST/GET `/process/books`
     */
    @Resource("/books")
    @Suppress("unused")
    class Books(val parent: BookProcessing = BookProcessing())


    /**
     * Triggers integration for collected books (either API or SCRAP).
     *
     * POST `/process/collected-books`
     */
    @Resource("/collected-books")
    @Suppress("unused")
    class CollectedBooksIntegration(val parent: BookProcessing = BookProcessing(), val source: String)
}
