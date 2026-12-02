package org.opira.common.routes

import io.ktor.resources.Resource

/**
 * Type-safe Ktor resources for book registration endpoints.
 *
 * Base path: `/books`
 */
@Resource("/books")
class BookRegistrationRoutes {

    /**
     * Registers a single book.
     *
     * POST `/books/register`
     */
    @Resource("/register")
    @Suppress("unused")
    class Register(val parent: BookRegistrationRoutes = BookRegistrationRoutes())
}
