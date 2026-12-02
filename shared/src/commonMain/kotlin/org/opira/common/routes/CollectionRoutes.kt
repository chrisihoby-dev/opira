package org.opira.common.routes

import io.ktor.resources.Resource
import org.opira.book.domain.model.book.scraped.CollectionType
import org.opira.book.domain.model.book.scraped.DataSource

/**
 * Type-safe Ktor resources for collection-related endpoints.
 *
 * Base path: `/collection`
 */
@Resource("/collection")
class CollectionRoute {
    /**
     * Endpoint that operates on books within the collection context.
     *
     * POST `/collection/books`
     */
    @Resource("/books")
    @Suppress("unused")
    class Books(val parent: CollectionRoute = CollectionRoute())

    /**
     * Endpoint that operates on urls to collect within the collection context.
     *
     * POST `/collection/urls`
     */
    @Resource("/urls")
    @Suppress("unused")
    class UrlsToScrap(val parent: CollectionRoute = CollectionRoute())

    @Resource("/sessions")
    @Suppress("unused")
    data class Sessions(
        val parent: CollectionRoute = CollectionRoute(),
        val page: Int = 0,
        val pageSize: Int = 10,
        val status: String? = null,
        val type: CollectionType? = null,
        val dataSource: DataSource? = null,
        val startDate: String? = null,
        val endDate: String? = null
    )

    @Resource("/session")
    @Suppress("unused")
    class Session(val parent: CollectionRoute = CollectionRoute()) {
        @Resource("/start")
        class Start(val parent: Session = Session())

        @Resource("/{sessionId}")
        class Status(val parent: Session = Session(), val sessionId: String)

        @Resource("/{sessionId}/pause")
        class Pause(val parent: Session = Session(), val sessionId: String)

        @Resource("/{sessionId}/resume")
        class Resume(val parent: Session = Session(), val sessionId: String)
    }
}
