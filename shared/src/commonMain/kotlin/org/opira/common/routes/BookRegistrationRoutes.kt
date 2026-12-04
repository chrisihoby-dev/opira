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

    /**
     * The sources whose collected covers this stack copies into its own storage, for the notice admins see.
     *
     * GET `/books/covers/copied-sources`
     */
    @Resource("/covers/copied-sources")
    @Suppress("unused")
    class CopiedCoverSources(val parent: BookRegistrationRoutes = BookRegistrationRoutes())
}
