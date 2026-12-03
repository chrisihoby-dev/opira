package org.opira.scrapapi.scraper.adapters.inbound.documentation

import io.github.smiley4.ktoropenapi.config.ResponsesConfig
import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.Conflict
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.HttpStatusCode.Companion.UnprocessableEntity
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.scrapapi.scraper.adapters.inbound.collection.handler.PAUSE_CONFLICT_MESSAGE
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.BooksCollectionRequest
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.CollectionSessionResponse
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.CollectionSessionsPagedResponse
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.CollectionTypeDto
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.DataSourceDto
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.ResumeSessionRequest
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.ScrapItemInfoDto
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.UrlsToCollectRequest

private const val INTERNAL_SERVER_ERROR = "Internal server error"
private const val INTERNAL_SERVER_ERROR_EXAMPLE = "internal server error example"

// Documentation for the POST /collection/books endpoint

fun RouteConfig.collectionUrlsToScrapDoc() {
    summary = "Collect specific URLs"
    description = "Launch the collection process for a list of provided URLs and return the results immediately"
    request {
        body<UrlsToCollectRequest> {
            example("urls to collect example") {
                description = "Request to collect specific book URLs"
                value = UrlsToCollectRequest(
                    urls = listOf(
                        "https://books.toscrape.com/catalogue/sharp-objects_997/index.html",
                        "https://books.toscrape.com/catalogue/the-girl-in-the-ice-dci-erika-foster-1_65/index.html"
                    )
                )
            }
        }
    }
    response {
        OK to {
            description = "Collection completed"
            body<List<ScrapItemInfoDto>> {
                example("mixed results example") {
                    description = "A list of scraped results, which can include successful books or different types of errors (e.g. a page the site refused)"
                    value = listOf(
                        ScrapItemInfoDto.ScrapedBookDto(
                            id = "12345",
                            title = "Sharp Objects",
                            price = "39.99",
                            cover = "https://example.com/cover.jpg",
                            authors = listOf("Gillian Flynn")
                        ),
                        ScrapItemInfoDto.ScrapAccessRefusedErrorDto(
                            error = "Access refused by the site (HTTP 403)",
                            pageUrl = "https://books.toscrape.com/catalogue/the-girl-in-the-ice-dci-erika-foster-1_65/index.html"
                        )
                    )
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<String> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = INTERNAL_SERVER_ERROR
                }
            }
        }
    }
}

private fun ResponsesConfig.unauthorizedResponse() {
    Unauthorized to {
        description = "Unauthorized access due to missing or invalid JWT Bearer token"
        body<ApiError> {
            example("unauthorized example") {
                description = "Missing or invalid token"
                value = ApiError(Unauthorized.value, listOf("Token is not valid or has expired"))
            }
        }
    }
}

fun RouteConfig.collectionSessionStartDoc() {
    summary = "Start stateful collection session"
    description = """
        Creates a stateful data collection session and returns the session ID immediately.
        
        This endpoint supports collection from 3 distinct data sources:
        1. **Books to Scrape (Scraping)**: Needs `type = SCRAPE`, `dataSource = BOOKS_TO_SCRAPE`. `searchText` names a category of books.toscrape.com, a demo bookstore built for scraping practice (it has no search; blank collects the whole catalogue).
        2. **Google Books (API)**: Needs `type = API`, `dataSource = GOOGLE_BOOKS`. Needs `label` (e.g. subject, author, isbn, intitle) and `query`.
        3. **Project Gutenberg (API, through Gutendex)**: Needs `type = API`, `dataSource = GUTENBERG`. Needs `query` (titles and authors). Only public-domain books with an EPUB are collected.
        
        All cases accept optional `concurrency` (default 3) and `delayMs` (default 0).
        
        **Note:** The system will automatically extract the `userId` from the JWT token's `sub` claim and attach it as the `initiatedBy` identifier for the session to maintain an audit trail.
    """.trimIndent()
    securitySchemeNames("JwtBearer")
    request {
        body<BooksCollectionRequest> {
            example("books to scrape example") {
                description = "Request parameters to start a stateful scraping session over one category of books.toscrape.com"
                value = BooksCollectionRequest(
                    type = CollectionTypeDto.SCRAPE,
                    dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                    searchText = "Mystery",
                    concurrency = 3,
                    delayMs = 0L
                )
            }
            example("gutenberg api example") {
                description = "Request parameters to start a stateful Project Gutenberg API session (through Gutendex)"
                value = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GUTENBERG,
                    query = "Pride and Prejudice",
                    concurrency = 3,
                    delayMs = 0L
                )
            }
            example("api ingestion example") {
                description = "Request parameters to start a stateful Google Books API ingestion session by title search"
                value = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "intitle",
                    query = "Kotlin",
                    concurrency = 5,
                    delayMs = 500L
                )
            }
        }
    }
    response {
        OK to {
            description = "Stateful collection session started successfully"
            body<Map<String, String>> {
                example("session started example") {
                    description = "Returns the created session ID"
                    value = mapOf("sessionId" to "d9b2b2b2-b2b2-b2b2-b2b2-d9b2b2b2b2b2")
                }
            }
        }
        BadRequest to {
            description = "Bad Request"
            body<ApiError> {
                example("bad request example") {
                    description = "Invalid request input parameters"
                    value = ApiError(BadRequest.value, listOf("Invalid URL format"))
                }
            }
        }
        UnprocessableEntity to {
            description = "The source cannot serve the target, so no session is created"
            body<Map<String, String>> {
                example("unknown books.toscrape.com category example") {
                    description = "The search text of a books.toscrape.com session matches no category of the site"
                    value = mapOf(
                        "error" to "books.toscrape.com has no category matching 'Austen'. Its categories are: Travel, Mystery, ...",
                    )
                }
            }
        }
        unauthorizedResponse()
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<String> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = INTERNAL_SERVER_ERROR
                }
            }
        }
    }
}

fun RouteConfig.collectionSessionStatusDoc() {
    summary = "Get stateful collection session status"
    description = "Retrieve session statistics and current status. Only sessions initiated by the authenticated user are accessible."
    securitySchemeNames("JwtBearer")
    request {
        pathParameter<String>("sessionId") {
            description = "The unique identifier of the collection session"
        }
    }
    response {
        OK to {
            description = "Collection session status retrieved successfully"
            body<CollectionSessionResponse> {
                example("active session status example") {
                    description = "Example of an active collection session status"
                    value = CollectionSessionResponse(
                        id = "d9b2b2b2-b2b2-b2b2-b2b2-d9b2b2b2b2b2",
                        type = CollectionTypeDto.SCRAPE,
                        dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                        searchText = "Mystery",
                        status = "IN_PROGRESS",
                        startedAt = "2026-06-09 18:00:00 UTC",
                        endedAt = null,
                        totalHarvested = 100,
                        totalScraped = 42,
                        totalSuccess = 40,
                        totalFailure = 2,
                        externalErrors = 0,
                        isHarvestingComplete = false,
                        concurrency = 3,
                        delayMs = 0L
                    )
                }
            }
        }
        unauthorizedResponse()
        NotFound to {
            description = "Session Not Found"
            body<ApiError> {
                example("session not found example") {
                    description = "The session ID does not match any existing session"
                    value = ApiError(NotFound.value, listOf("Session not found"))
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<String> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = INTERNAL_SERVER_ERROR
                }
            }
        }
    }
}

fun RouteConfig.collectionSessionPauseDoc() {
    summary = "Pause stateful collection session"
    description = "Pause active details scraping loop for the session. Only sessions initiated by the authenticated user are accessible."
    securitySchemeNames("JwtBearer")
    request {
        pathParameter<String>("sessionId") {
            description = "The unique identifier of the collection session to pause"
        }
    }
    response {
        OK to {
            description = "Collection session paused successfully"
            body<Map<String, String>> {
                example("session paused example") {
                    description = "Returns status of the pause action"
                    value = mapOf("status" to "paused")
                }
            }
        }
        BadRequest to {
            description = "Bad Request - Session cannot be paused in its current state"
            body<Map<String, String>> {
                example("session cannot be paused example") {
                    description = "Session is already paused, completed, or currently in an unpausable harvesting state"
                    value = mapOf("error" to "Session cannot be paused in its current state")
                }
            }
        }
        Conflict to {
            description = "Conflict - The session completed, failed or was paused by the engine while the pause was applied"
            body<Map<String, String>> {
                example("session changed meanwhile example") {
                    description = "The session kept the status it reached meanwhile, given in `status`"
                    value = mapOf("error" to PAUSE_CONFLICT_MESSAGE, "status" to "COMPLETED")
                }
            }
        }
        unauthorizedResponse()
        NotFound to {
            description = "Session Not Found"
            body<ApiError> {
                example("session not found example") {
                    description = "The session ID does not match any existing session"
                    value = ApiError(NotFound.value, listOf("Session not found"))
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<String> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = INTERNAL_SERVER_ERROR
                }
            }
        }
    }
}

fun RouteConfig.collectionSessionResumeDoc() {
    summary = "Resume stateful collection session"
    description = "Resume details collection loop for the session, with optional overrides for concurrency and delay. Only sessions initiated by the authenticated user are accessible."
    securitySchemeNames("JwtBearer")
    request {
        pathParameter<String>("sessionId") {
            description = "The unique identifier of the collection session to resume"
        }
        body<ResumeSessionRequest> {
            example("resume overrides example") {
                description = "Optional configuration override to apply when resuming"
                value = ResumeSessionRequest(
                    concurrency = 1,
                    delayMs = 2000L
                )
            }
        }
    }
    response {
        OK to {
            description = "Collection session resumed successfully"
            body<Map<String, String>> {
                example("session resumed example") {
                    description = "Returns status of the resume action"
                    value = mapOf("status" to "resuming")
                }
            }
        }
        BadRequest to {
            description = "Bad Request - Session cannot be resumed in its current state"
            body<Map<String, String>> {
                example("session cannot be resumed example") {
                    description = "Session is not in PAUSED status"
                    value = mapOf("error" to "Session cannot be resumed in its current state")
                }
            }
        }
        unauthorizedResponse()
        NotFound to {
            description = "Session Not Found"
            body<ApiError> {
                example("session not found example") {
                    description = "The session ID does not match any existing session"
                    value = ApiError(NotFound.value, listOf("Session not found"))
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<String> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = INTERNAL_SERVER_ERROR
                }
            }
        }
    }
}

fun RouteConfig.collectionSessionProgressStreamDoc() {
    summary = "WebSocket for session progress"
    description = """
        WebSocket endpoint that streams real-time stateful collection progress for a specific session. Only sessions initiated by the authenticated user are accessible.

        **Connection**: Connect to `ws://host:port/collection/session/{sessionId}/progress`

        **Progress Messages** (sent by server every second):
        ```json
        {
          "status": "IN_PROGRESS",
          "totalHarvested": 100,
          "totalScraped": 42,
          "totalSuccess": 40,
          "totalFailure": 2,
          "externalErrors": 0
        }
        ```

        **Connection Close**:
        The connection will close with normal status (1000) when the session transitions to COMPLETED or FAILED, or on error.
    """.trimIndent()
}

fun RouteConfig.collectionSessionsDoc() {
    summary = "Get paginated and filtered list of collection sessions"
    description = "Retrieve collection sessions with optional pagination and filters (status, type, startDate, endDate). Only sessions initiated by the authenticated user are accessible."
    securitySchemeNames("JwtBearer")
    request {
        queryParameter<Int>("page") {
            description = "Page number for pagination (zero-based, defaults to 0)"
        }
        queryParameter<Int>("pageSize") {
            description = "Number of items per page (defaults to 10)"
        }
        queryParameter<String>("status") {
            description = "Filter sessions by status (PENDING, HARVESTING, HARVESTED, IN_PROGRESS, PAUSED, COMPLETED, FAILED)"
        }
        queryParameter<String>("type") {
            description = "Filter sessions by type (scrape or api)"
        }
        queryParameter<String>("dataSource") {
            description = "Filter sessions by data source (books-to-scrape, gutenberg, google-books)"
        }
        queryParameter<String>("startDate") {
            description = "Filter sessions started on or after this date/time (YYYY-MM-DD or ISO-8601 UTC)"
        }
        queryParameter<String>("endDate") {
            description = "Filter sessions started on or before this date/time (YYYY-MM-DD or ISO-8601 UTC)"
        }
    }
    response {
        OK to {
            description = "Collection sessions retrieved successfully"
            body<CollectionSessionsPagedResponse> {
                example("paged sessions list example") {
                    description = "Example of a paged sessions list response"
                    value = CollectionSessionsPagedResponse(
                        items = listOf(
                            CollectionSessionResponse(
                                id = "d9b2b2b2-b2b2-b2b2-b2b2-d9b2b2b2b2b2",
                                type = CollectionTypeDto.SCRAPE,
                                dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                                searchText = "Mystery",
                                status = "COMPLETED",
                                startedAt = "2026-06-09 18:00:00 UTC",
                                endedAt = "2026-06-09 18:30:00 UTC",
                                totalHarvested = 100,
                                totalScraped = 100,
                                totalSuccess = 95,
                                totalFailure = 5,
                                externalErrors = 0,
                                isHarvestingComplete = true
                            )
                        ),
                        currentPage = 0,
                        pageSize = 10,
                        totalCount = 1,
                        totalPages = 1,
                        hasNext = false,
                        hasPrevious = false
                    )
                }
            }
        }
        unauthorizedResponse()
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<String> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = INTERNAL_SERVER_ERROR
                }
            }
        }
    }
}
