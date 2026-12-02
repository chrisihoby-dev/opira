package org.opira.common.routes

import io.ktor.resources.Resource

/**
 * Type-safe Ktor resources for endpoints dealing with book error handling/fixing.
 *
 * Base path: `/books/errors`
 */
@Resource("/books/errors")
class BookErrorsHandlingRoutes {
    /**
     * Asks the AI to propose a fix for one erroneous book (the book id travels in the request body).
     *
     * POST `/books/errors/ai-fix`
     */
    @Resource("/ai-fix")
    @Suppress("unused")
    class AiFix(
        val parent: BookErrorsHandlingRoutes = BookErrorsHandlingRoutes(),
    )
}
