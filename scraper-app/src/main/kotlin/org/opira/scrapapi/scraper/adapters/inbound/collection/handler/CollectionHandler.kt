package org.opira.scrapapi.scraper.adapters.inbound.collection.handler

import arrow.core.raise.catch
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.RoutingContext
import io.ktor.server.websocket.sendSerialized
import io.ktor.websocket.CloseReason
import io.ktor.websocket.close
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.collection.PauseOutcome
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.canPause
import org.opira.book.domain.model.book.scraped.canResume
import org.opira.book.domain.model.book.scraped.dataSource
import org.opira.common.routes.CollectionRoute
import org.opira.common.routes.CollectionRoute.Session.Status
import org.opira.common.routes.CollectionRoute.Sessions
import org.opira.common.utils.KtorTypedRequestHandlerFn
import org.opira.common.utils.KtorWebSocketHandlerFn
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.CollectionService
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.BooksCollectionRequest
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.DataSourceDto
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.ResumeSessionRequest
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.UrlsToCollectRequest
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.toDto
import org.opira.common.security.isSafePublicUrl
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.toResponse
import org.slf4j.LoggerFactory
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.StartCollectionOutcome

/** The 409 answer of a pause that lost the race: the session left its pausable status between the check and the pause. */
const val PAUSE_CONFLICT_MESSAGE = "The session completed, failed or was paused by the engine before the pause was applied"

class CollectionHandler(
    private val collectionService: CollectionService
) {
    private val logger = LoggerFactory.getLogger(CollectionHandler::class.java)

    private suspend fun RoutingContext.withAuthorizedSession(
        sessionId: String,
        block: suspend RoutingContext.(CollectionSession) -> Unit
    ) {
        val principal = call.principal<JWTPrincipal>()
        val userId = principal?.payload?.getClaim("sub")?.asString()

        if (userId.isNullOrBlank()) {
            call.respond(status = HttpStatusCode.Unauthorized, message = mapOf("error" to "Missing or invalid token: user ID not found"))
            return
        }
        val session = collectionService.getCollectionSession(sessionId)
        if (session == null || session.initiatedBy != userId) {
            call.respond(status = HttpStatusCode.NotFound, message = "Session not found")
            return
        }
        block(session)
    }

    fun handleStartSession(): KtorTypedRequestHandlerFn<CollectionRoute.Session.Start> = {
        val request = call.receive<BooksCollectionRequest>()
        val principal = call.principal<JWTPrincipal>()
        val userId = principal?.payload?.getClaim("sub")?.asString()

        if (userId.isNullOrBlank()) {
            call.respond(status = HttpStatusCode.Unauthorized, message = mapOf("error" to "Missing or invalid token: user ID not found"))
        } else {
            val validationErrors = request.validate()
            if (validationErrors.isNotEmpty()) {
                logger.warn("Rejecting invalid collection start request for user $userId: ${validationErrors.joinToString("; ")}")
                call.respond(status = HttpStatusCode.BadRequest, message = mapOf("error" to validationErrors.joinToString("; ")))
            } else {
                if (request.dataSource == DataSourceDto.GOOGLE_BOOKS) {
                    logger.info("Starting Google Books collection session for user $userId (query: ${request.query})")
                }
                when (val outcome = collectionService.startCollection(request.toTarget(initiatedBy = userId))) {
                    is StartCollectionOutcome.Started -> call.respond(status = OK, message = mapOf("sessionId" to outcome.sessionId))
                    is StartCollectionOutcome.Rejected ->
                        call.respond(status = HttpStatusCode.UnprocessableEntity, message = mapOf("error" to outcome.reason))
                }
            }
        }
    }

    fun handlePauseSession(): KtorTypedRequestHandlerFn<CollectionRoute.Session.Pause> = { resource ->
        withAuthorizedSession(resource.sessionId) { session ->
            if (!session.canPause) {
                call.respond(status = HttpStatusCode.BadRequest, message = mapOf("error" to "Session cannot be paused in its current state"))
            } else {
                when (val outcome = collectionService.pauseCollection(resource.sessionId)) {
                    PauseOutcome.Paused -> call.respond(status = OK, message = mapOf("status" to "paused"))
                    // The engine completed, failed or paused the session since the check above: say which status it kept.
                    is PauseOutcome.NotPaused -> call.respond(
                        status = HttpStatusCode.Conflict,
                        message = buildMap {
                            put("error", PAUSE_CONFLICT_MESSAGE)
                            outcome.currentStatus?.let { put("status", it.name) }
                        }
                    )
                }
            }
        }
    }

    fun handleResumeSession(): KtorTypedRequestHandlerFn<CollectionRoute.Session.Resume> = { resource ->
        withAuthorizedSession(resource.sessionId) { session ->
            if (!session.canResume) {
                call.respond(status = HttpStatusCode.BadRequest, message = mapOf("error" to "Session cannot be resumed in its current state"))
            } else {
                val request: ResumeSessionRequest? = catch({ call.receive<ResumeSessionRequest>() }) { null }
                val sanitized = when (session.dataSource) {
                    // Exhaustive on purpose: a new source has to choose its pace limits here.
                    DataSource.GOOGLE_BOOKS -> request?.forGoogleBooks()
                    DataSource.CROSSREF -> request?.forCrossref()
                    DataSource.BOOKS_TO_SCRAPE -> request?.forBooksToScrape()
                    DataSource.GUTENBERG -> request?.forGutenberg()
                }
                val (effectiveConc, effectiveDelay) = sanitized?.concurrency to sanitized?.delayMs
                call.application.launch {
                    collectionService.resumeCollection(
                        sessionId = resource.sessionId,
                        concurrency = effectiveConc,
                        delayMs = effectiveDelay
                    )
                }
                call.respond(status = OK, message = mapOf("status" to "resuming"))
            }
        }
    }

    fun handleGetSessionStatus(): KtorTypedRequestHandlerFn<Status> = { resource ->
        withAuthorizedSession(resource.sessionId) { session ->
            call.respond(status = OK, message = session.toResponse())
        }
    }

    fun handleListSessions(): KtorTypedRequestHandlerFn<Sessions> = { resource ->
        val principal = call.principal<JWTPrincipal>()
        val userId = principal?.payload?.getClaim("sub")?.asString()

        if (userId.isNullOrBlank()) {
            call.respond(status = HttpStatusCode.Unauthorized, message = mapOf("error" to "Missing or invalid token: user ID not found"))
        } else {
            val response = collectionService.listCollectionSessions(
                page = resource.page,
                pageSize = resource.pageSize,
                status = resource.status,
                type = resource.type,
                dataSource = resource.dataSource,
                startDate = resource.startDate,
                endDate = resource.endDate,
                initiatedBy = userId
            )
            call.respond(status = OK, message = response)
        }
    }

    fun handleSessionProgressWebSocket(): KtorWebSocketHandlerFn = {
        val sessionId = call.parameters["sessionId"] ?: throw IllegalArgumentException("Missing sessionId")
        val principal = call.principal<JWTPrincipal>()
        val userId = principal?.payload?.getClaim("sub")?.asString()

        if (userId.isNullOrBlank()) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Missing or invalid token: user ID not found"))
        } else {
            val session = collectionService.getCollectionSession(sessionId)
            if (session == null || session.initiatedBy != userId) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Session not found or access denied"))
            } else {
                collectionService.handleSessionProgressWebSocket(
                    sessionId = sessionId,
                    sendProgress = { sendSerialized(it) },
                    closeSession = { close(it) }
                )
            }
        }
    }

    fun handleUrlsToScrap(): KtorTypedRequestHandlerFn<CollectionRoute.UrlsToScrap> = {
        val request = call.receive<UrlsToCollectRequest>()
        val unsafeUrls = request.urls.filterNot(::isSafePublicUrl)
        if (unsafeUrls.isNotEmpty()) {
            call.respond(
                status = HttpStatusCode.BadRequest,
                message = mapOf("error" to "Blocked unsafe or internal URL(s): $unsafeUrls")
            )
        } else {
            val dtos = collectionService.getCollectedItems(request.urls).map { item -> item.toDto() }
            call.respond(status = OK, message = dtos)
        }
    }
}
