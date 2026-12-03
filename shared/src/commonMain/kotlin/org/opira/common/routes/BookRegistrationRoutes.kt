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

    /**
     * Stores a cover image an admin uploads (the raw file as the body) and answers its path, which the book is then
     * registered with.
     *
     * POST `/books/covers`
     */
    @Resource("/covers")
    @Suppress("unused")
    class Covers(val parent: BookRegistrationRoutes = BookRegistrationRoutes())
}
