package org.opira.bookapi.application.adapters.inbound.routers.openapidocs

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.PayloadTooLarge
import io.ktor.http.HttpStatusCode.Companion.ServiceUnavailable
import io.ktor.http.HttpStatusCode.Companion.TooManyRequests
import io.ktor.http.HttpStatusCode.Companion.UnprocessableEntity
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import org.opira.bookapi.application.adapters.inbound.book.service.COVER_TOO_LARGE
import org.opira.bookapi.application.adapters.inbound.book.service.EXTERNAL_ERROR
import org.opira.bookapi.application.adapters.inbound.book.service.VALIDATION_ERROR
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.NOT_FOUND_ERROR
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.NO_PROPOSAL_ERROR
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.QUOTA_EXCEEDED_ERROR
import org.opira.bookapi.application.adapters.inbound.collection.service.dtos.IntegrationProcessReport
import org.opira.common.adapters.outbound.book.dtos.BookDto
import org.opira.common.adapters.outbound.book.dtos.BookSummaryDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse
import org.opira.common.dtos.AiFixFieldOrigin
import org.opira.common.dtos.AiFixResponse
import org.opira.common.dtos.AiFixedBook
import org.opira.common.dtos.BookErrorRequest
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.dtos.BookResponse
import org.opira.common.dtos.CollectedBookDto
import org.opira.common.dtos.CopiedCoverSource
import org.opira.common.dtos.CopiedCoverSourcesResponse
import org.opira.common.dtos.CoverUploadResponse
import org.opira.common.adapters.outbound.book.dtos.ValidationFailedSummaryDto
import org.opira.common.adapters.outbound.book.dtos.InfrastructureErrorSummaryDto
import org.opira.common.adapters.outbound.book.dtos.PageParsingErrorSummaryDto
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookErrorDto
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookDto
import org.opira.common.adapters.outbound.book.dtos.ValidationFailedDto
import org.opira.common.adapters.outbound.book.dtos.PageParsingErrorDto
import org.opira.common.adapters.outbound.book.dtos.InfrastructureErrorDto

/**
 * OpenAPI helper builders for documenting book-related endpoints.
 *
 * These extension functions are plugged into typed Ktor resource routes to describe
 * request parameters and example response payloads for the generated OpenAPI/Swagger docs.
 * Only documentation strings are defined here – no runtime behavior.
 */
// Common constants
private const val INTERNAL_SERVER_ERROR_EXAMPLE = "internal server error example"


private const val BOOK_COUNT = 3



/**
 * Documents: POST `/books/errors/ai-fix`.
 *
 * Accepts the id of an erroneous book and returns a fix proposal (nothing is stored)
 * as a sealed response type [AiFixResponse] (either success with the proposed book or failure with an error message):
 * - 200 OK with the proposal; it may be partial and says where each value came from
 * - 422 Unprocessable Entity when no value could be proposed
 * - 429 Too Many Requests when the admin sent too many requests in a minute or the daily allowance is used up
 * - 404 Not Found when no erroneous book has the given id
 * - 500 Internal Server Error when the AI call or another dependency fails
 */
fun RouteConfig.fixBookErrorsDoc() {
    summary = "Fix book errors"
    description =
        "Proposes values for the mandatory fields missing from a stored erroneous book. The server re-checks the stored record, so only the id matters. The proposal says which values were written by an AI and must be reviewed before saving. Requires 'admin' role."
    securitySchemeNames("JwtBearer")
    request {
        body<BookErrorRequest> {
            description = "Id of the erroneous book (the errors list is ignored: the server re-checks the stored record)"
            example("fix request example") {
                description = "Example of a request to fix a book"
                value = BookErrorRequest(
                    id = "1",
                    errors = listOf("Invalid ISBN format")
                )
            }
        }
    }
    response {
        OK to {
            description = "Fix succeeded"
            body<AiFixResponse.AiFixSuccessResponse> {
                example("fix success response example") {
                    description = "A partial proposal: the ISBN comes from a catalog, the description was written by an AI, the cover is still missing"
                    value = AiFixResponse.AiFixSuccessResponse(
                        fixedBook = AiFixedBook(
                            id = "1",
                            title = "Clean Code: A Handbook of Agile Software Craftsmanship",
                            cover = null,
                            categories = listOf("Programming", "Software Engineering"),
                            description = "Even bad code can function. But if code isn't clean, it can bring a development organization to its knees.",
                            isbn = "9780132350884",
                            authors = listOf("Robert C. Martin"),
                            pageCount = 464,
                            language = "en",
                            publishedDate = "2008-08-01",
                        ),
                        fieldOrigins = mapOf("isbn" to AiFixFieldOrigin.LOOKUP, "description" to AiFixFieldOrigin.AI),
                        fieldSources = mapOf("isbn" to "Open Library (OL45883W), edition published 2008"),
                        stillMissing = listOf("cover"),
                        warnings = listOf("Cover not found: no catalog record had a cover for this book, and a cover is never taken from a language model."),
                    )
                }
            }
        }
        UnprocessableEntity to {
            description = "No value could be proposed"
            body<AiFixResponse.AiFixFailureResponse> {
                example("fix no proposal response example") {
                    description = "Nothing usable: the record has no title and no valid ISBN, or the AI answered nothing valid"
                    value = AiFixResponse.AiFixFailureResponse(
                        failureType = NO_PROPOSAL_ERROR,
                        error = "The record has no title and no valid ISBN, so there is nothing to search or ask about."
                    )
                }
            }
        }
        TooManyRequests to {
            description = "A usage limit was reached; the Retry-After header says how long to wait"
            body<AiFixResponse.AiFixFailureResponse> {
                example("fix quota exceeded response example") {
                    description = "One admin sent too many requests in a minute, or the daily allowance is used up"
                    value = AiFixResponse.AiFixFailureResponse(
                        failureType = QUOTA_EXCEEDED_ERROR,
                        error = "You are sending fix requests too quickly. Try again in 30 seconds.",
                        retryAfterSeconds = 30,
                    )
                }
            }
        }
        NotFound to {
            description = "Erroneous book not found"
            body<AiFixResponse.AiFixFailureResponse> {
                example("fix not found response example") {
                    description = "Example of a fix request for an unknown erroneous book id"
                    value = AiFixResponse.AiFixFailureResponse(
                        failureType = NOT_FOUND_ERROR,
                        error = "Erroneous book with id 1 not found."
                    )
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<AiFixResponse.AiFixFailureResponse> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = AiFixResponse.AiFixFailureResponse(
                        failureType = EXTERNAL_ERROR,
                        error = "Unexpected error while processing the request"
                    )
                }
            }
        }

    }
}

/**
 * Documents: POST `/books/register` (signed-in admins only).
 *
 * Accepts a [BookInfosRequest] and returns:
 * - 200 OK with a confirmation message body (String) on success
 * - 400 Bad Request with [BookResponse.Failure] when `type == VALIDATION_ERROR`
 * - 500 Internal Server Error with [BookResponse.Failure] when `type == EXTERNAL_ERROR`
 */
fun RouteConfig.bookRegistrationDoc() {
    summary = "Book registration"
    description = "Validate and register a single book. Requires 'admin' role."
    securitySchemeNames("JwtBearer")

    request {
        body<BookInfosRequest> {
            description = "Book information to register"
            example("book registration request example") {
                description = "Minimal book data to validate/register"
                value = BookInfosRequest(
                    id = "book-123",
                    title = "Domain-Driven Design",
                    cover = "https://example.com/covers/ddd.jpg",
                    categories = listOf("Software", "Architecture"),
                    description = "Tackling complexity in the heart of software.",
                    isbn = "978-0321125217",
                    authors = listOf("Eric Evans"),
                    pageCount = 560,
                    publishedYear = 2003,
                    previewLink = null,
                    price = 54.99f,
                    publishedDate = "2003-08-30",
                    language = "en"
                )
            }
        }
    }
    response {
        OK to {
            description = "Registration success"
            body<String> {
                example("book registration success example") {
                    description = "Successful registration"
                    value = "Book registered successfully."
                }
            }
        }
        BadRequest to {
            description = "Validation error"
            body<BookResponse.Failure> {
                example("book registration validation error example") {
                    description = "Example of validation failure"
                    value = BookResponse.Failure(
                        type = VALIDATION_ERROR,
                        errors = listOf("Title should not be empty", "At least one author is required")
                    )
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<BookResponse.Failure> {
                example("book registration external error example") {
                    description = INTERNAL_SERVER_ERROR
                    value = BookResponse.Failure(
                        type = EXTERNAL_ERROR,
                        errors = listOf("Upstream service not reachable", "Timeout while fetching metadata")
                    )
                }
            }
        }
    }
}

/**
 * Documents: GET `/books/covers/copied-sources` (signed-in admins only).
 *
 * Returns 200 OK with a [CopiedCoverSourcesResponse]: the sources whose collected covers this stack copies into its
 * own storage, empty when copying is off (the default).
 */
fun RouteConfig.copiedCoverSourcesDoc() {
    summary = "Sources whose covers are copied"
    description = "The sources whose collected covers this stack copies into its own storage (COVER_COPY_SOURCES), " +
        "each with its host and the link to its terms. Empty when copying is off, as by default. Requires 'admin' role."
    securitySchemeNames("JwtBearer")
    response {
        OK to {
            description = "The switched-on sources"
            body<CopiedCoverSourcesResponse> {
                example("copied cover sources example") {
                    value = CopiedCoverSourcesResponse(
                        listOf(
                            CopiedCoverSource(
                                name = "gutenberg",
                                host = "gutenberg.org",
                                termsUrl = "https://www.gutenberg.org/policy/robot_access.html",
                            ),
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Documents: POST `/books/covers` (signed-in admins only).
 *
 * The body is the image file itself. Returns:
 * - 200 OK with a [CoverUploadResponse] (the path the book is then registered with as its cover)
 * - 400 Bad Request with [BookResponse.Failure] when the file is empty or not a JPEG, PNG, WebP or GIF image
 * - 413 Payload Too Large with [BookResponse.Failure] when it is over 5 MB
 * - 500 Internal Server Error with [BookResponse.Failure] when the storage failed
 */
fun RouteConfig.bookCoverUploadDoc() {
    summary = "Cover upload"
    description = "Stores a cover image and answers its path on the stack's own storage. The type is read from the " +
        "file's bytes, never from its name or declared type. At most 5 MB. Requires 'admin' role."
    securitySchemeNames("JwtBearer")
    request {
        body<ByteArray> {
            description = "The image file (JPEG, PNG, WebP or GIF)"
            mediaTypes(ContentType.Image.JPEG, ContentType.Image.PNG, ContentType("image", "webp"), ContentType.Image.GIF)
        }
    }
    response {
        OK to {
            description = "Cover stored"
            body<CoverUploadResponse> {
                example("cover upload success example") {
                    value = CoverUploadResponse(
                        path = "/storage/v1/object/public/images/books-cover/" +
                            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.png"
                    )
                }
            }
        }
        BadRequest to {
            description = "The file is empty or not an accepted image"
            body<BookResponse.Failure> {
                example("cover upload not an image example") {
                    value = BookResponse.Failure(
                        type = VALIDATION_ERROR,
                        errors = listOf("Please select a valid raster image file (PNG, JPG, WEBP, or GIF). SVG is not allowed.")
                    )
                }
            }
        }
        PayloadTooLarge to {
            description = "The file is over 5 MB"
            body<BookResponse.Failure> {
                example("cover upload too large example") {
                    value = BookResponse.Failure(type = COVER_TOO_LARGE, errors = listOf("Image is too large (max 5 MB)."))
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<BookResponse.Failure> {
                example("cover upload storage error example") {
                    value = BookResponse.Failure(
                        type = EXTERNAL_ERROR,
                        errors = listOf("The cover could not be stored. Try again later.")
                    )
                }
            }
        }
    }
}


/**
 * Documents: GET `/search/books`.
 *
 * Describes search parameters and provides a successful [BookSearchResponse] example.
 */
fun RouteConfig.bookSearchDoc() {
    summary = "Search for books"
    description = "Search for books by a search term, narrow them by language, category, author and publication " +
        "year, and optionally get the counts that narrow the search (facets). Without a search term the books are " +
        "listed in a stable order and can be read page by page with a cursor (afterId)."
    request {
        queryParameter<String>("searchTerm") {
            description = "Term to search for in book titles, descriptions, authors, categories and ISBN " +
                "(at most 200 characters)"
            required = false
        }
        queryParameter<Int>("page") {
            description = "Page number for pagination (zero-based)"
            required = false
        }
        queryParameter<Int>("pageSize") {
            description = "Number of items per page (1 to 100)"
            required = false
        }
        queryParameter<String>("source") {
            description = "Filter by source (Scrap, API). If null or invalid, fetches from all sources"
            required = false
        }
        queryParameter<List<String>>("language") {
            description = "Repeatable. A language as a code or an English name (en, eng, English). A book in any " +
                "of the given languages is kept. At most 10 values."
            required = false
        }
        queryParameter<List<String>>("category") {
            description = "Repeatable. A category (only its heading counts: 'Dinosaurs -- Juvenile literature' is " +
                "'Dinosaurs'), in any case. A book in any of the given categories is kept. At most 10 values."
            required = false
        }
        queryParameter<List<String>>("author") {
            description = "Repeatable. An author's exact name. A book by any of the given authors is kept. At most " +
                "10 values."
            required = false
        }
        queryParameter<Int>("yearFrom") {
            description = "First publication year kept. A book with no known publication year is never kept."
            required = false
        }
        queryParameter<Int>("yearTo") {
            description = "Last publication year kept."
            required = false
        }
        queryParameter<String>("afterId") {
            description = "Only without a searchTerm: the nextCursor of the previous page, to continue after it."
            required = false
        }
        queryParameter<Boolean>("facets") {
            description = "True to also answer the counts that narrow the search: languages, decades, categories " +
                "and authors. Each facet ignores its own filter."
            required = false
        }
    }
    response {
        OK to {
            description = "Search results retrieved successfully"
            body<BookSearchResponse> {
                example("book search response example") {
                    description = "Example of successful book search results"
                    value = BookSearchResponse(
                        items = listOf(
                            BookSummaryDto(
                                id = "1",
                                source = "SCRAP",
                                title = "Clean Code: A Handbook of Agile Software Craftsmanship",
                                cover = "https://example.com/covers/clean-code.jpg",
                                categories = listOf("Programming", "Software Engineering"),
                                isbn = "978-0132350884",
                                authors = listOf("Robert C. Martin")
                            ),
                            BookSummaryDto(
                                id = "2",
                                source = "API",
                                title = "Design Patterns: Elements of Reusable Object-Oriented Software",
                                cover = "https://example.com/covers/design-patterns.jpg",
                                categories = listOf("Programming", "Software Design"),
                                isbn = "978-0201633610",
                                authors = listOf("Erich Gamma", "Richard Helm", "Ralph Johnson", "John Vlissides")
                            )
                        ),
                        totalCount = 42,
                        currentPage = 0,
                        pageSize = 20,
                        totalPages = BOOK_COUNT,
                        hasNext = true,
                        hasPrevious = false
                    )
                }
            }
        }
        BadRequest to {
            description = "A parameter is out of bounds or unknown (for example an unknown language or a bad cursor)"
            body<String>()
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<BookSearchErrorDto> {
                example("book search error example") {
                    description = "Example of error response when search fails"
                    value = BookSearchErrorDto(
                        error = "External API error",
                        cause = ""
                    )
                }
            }
        }
    }
}

/**
 * Documents: GET `/search/erroneous-books`.
 *
 * Describes search parameters and provides an example [ErroneousBookSearchResponse].
 */
fun RouteConfig.erroneousBookSearchDoc() {
    summary = "Search for erroneous books"
    description = "Search for erroneous books based on a search term with pagination support. Requires 'admin' role."
    securitySchemeNames("JwtBearer")
    request {
        queryParameter<String>("searchTerm") {
            description = "Words to search for. Every word must be found, in a book's title, authors, description or " +
                "ISBN, or in an error message; common words such as 'and' and 'of' are not required. Put words in " +
                "double quotes for an exact phrase, and a '-' before a word to leave it out (king -stephen). " +
                "An exact book id or url also matches."
            required = false
        }
        queryParameter<Int>("page") {
            description = "Page number for pagination (zero-based)"
            required = false
        }
        queryParameter<Int>("pageSize") {
            description = "Number of items per page"
            required = false
        }
        queryParameter<String>("source") {
            description = "Filter by source (Scrap, API). If null or invalid, fetches from all sources"
            required = false
        }
    }
    response {
        OK to {
            description = "Search results retrieved successfully"
            body<ErroneousBookSearchResponse> {
                example("erroneous book search response example") {
                    description = "Example of successful erroneous book search results"
                    value = ErroneousBookSearchResponse(
                        items = listOf(
                            ValidationFailedSummaryDto(
                                id = "1",
                                source = "API",
                                title = "Clean Code: A Handbook of Agile Software Craftsmanship",
                                cover = "https://example.com/covers/clean-code.jpg",
                                categories = listOf("Programming", "Software Engineering"),
                                isbn = "",
                                authors = listOf("Robert C. Martin"),
                                errors = listOf(ErroneousBookErrorDto("VALIDATION", "Invalid ISBN format"))
                            ),
                            InfrastructureErrorSummaryDto(
                                id = "2",
                                source = "SCRAP",
                                detailUrl = "https://example.com/books/design-patterns",
                                errors = listOf(ErroneousBookErrorDto("ACCESS_REFUSED", "The source refused access to the page (HTTP 403)"))
                            ),
                            PageParsingErrorSummaryDto(
                                id = "3",
                                source = "SCRAP",
                                title = "Design Patterns",
                                cover = "https://example.com/covers/design-patterns.jpg",
                                categories = listOf("Programming", "Software Design"),
                                isbn = "978-0201633610",
                                authors = listOf("Erich Gamma", "Richard Helm"),
                                detailUrl = "https://example.com/books/design-patterns",
                                errors = listOf(ErroneousBookErrorDto("PAGE_PARSING_ERROR", "Failed to extract required DOM element: description"))
                            )
                        ),
                        totalCount = 42,
                        currentPage = 0,
                        pageSize = 20,
                        totalPages = BOOK_COUNT,
                        hasNext = true,
                        hasPrevious = false
                    )
                }
            }
        }
        InternalServerError to {
            description = INTERNAL_SERVER_ERROR
            body<BookSearchErrorDto> {
                example("book search error example") {
                    description = "Example of error response when search fails"
                    value = BookSearchErrorDto(
                        error = "External API error",
                        cause = ""
                    )
                }
            }
        }
    }
}


/**
 * Documents: POST `/process/collected-books`.
 *
 * Accepts a list of [CollectedBookDto] and responds with an IntegrationProcessReport.
 */
fun RouteConfig.collectedBooksIntegrationDoc() {
    summary = "Collected book registration"
    description = "Save collected book information. Requires 'admin' role."
    securitySchemeNames("JwtBearer")

    request {
        queryParameter<String>("source") {
            description = "The source of the collected books (e.g., SCRAP, API)"
            required = true
        }
        body<List<CollectedBookDto>> {
            description = "Books from collector"
            example("register collected books") {
                description = "book collection infos"
                value = listOf(
                    CollectedBookDto.ScrapedBook(
                        id = "book-001",
                        title = "Effective Kotlin",
                        price = "39.99",
                        cover = "https://example.com/images/effective-kotlin.jpg",
                        category = "Programming",
                        detailUrl = "https://example.com/books/effective-kotlin",
                        description = "A practical guide to Kotlin best practices and idioms.",
                        isbn = "978-8395452826",
                        authors = listOf("Marcin Moskala")
                    ),
                    CollectedBookDto.ApiBook(
                        id = "book-002",
                        title = "Kotlin in Action",
                        price = "44.99",
                        cover = "https://example.com/images/kotlin-in-action.jpg",
                        category = "Programming",
                        description = "Kotlin in Action guides you step by step through the language...",
                        isbn = "978-1617293290",
                        authors = listOf("Dmitry Jemerov", "Svetlana Isakova"),
                        pageCount = 360,
                        publishedDate = "2017-02-19",
                        language = "en"
                    ),
                    CollectedBookDto.Error(
                        id = "book-003",
                        detailUrl = "https://example.com/books/error-book",
                        errorMessage = "Failed to extract required DOM element: title"
                    )
                )
            }
        }
    }
    response {
        OK to {
            description = "Collected book integration success"
            body<IntegrationProcessReport> {
                example("collected book integration success example") {
                    description = "Success response"
                    value = IntegrationProcessReport(
                        bookProcessedCount = 10,
                        bookProcessSuccessCount = 8,
                        bookProcessFailureCount = 2,
                        externalErrorsCount = 0
                    )
                }
            }
        }
        ServiceUnavailable to {
            description = "The valid books could not be saved. Send the batch again: a book sent twice is stored once."
            body<ApiError>()
        }

        InternalServerError to {
            body<String> {
                example("internal server error") {
                    description = INTERNAL_SERVER_ERROR
                    value = "External Error"
                }
            }
        }
    }
}

/**
 * Documents: GET `/books/{id}`.
 */
fun RouteConfig.bookDetailDoc() {
    summary = "Get book details"
    description = "Retrieves the detailed information of a specific book by ID or ISBN"
    request {
        pathParameter<String>("id") {
            description = "The ID or ISBN of the book"
        }
    }
    response {
        OK to {
            description = "Book retrieved successfully"
            body<BookDto> {
                example("book detail example") {
                    description = "Example of successful book retrieval"
                    value = BookDto(
                        id = "1",
                        source = "API",
                        title = "Clean Code: A Handbook of Agile Software Craftsmanship",
                        price = 35.99f,
                        cover = "https://example.com/covers/clean-code.jpg",
                        categories = listOf("Programming", "Software Engineering"),
                        description = "Even bad code can function. But if code isn't clean, it can bring a development organization to its knees.",
                        isbn = "978-0132350884",
                        createdAt = "2023-05-15T10:30:00Z",
                        updatedAt = "2023-06-20T14:45:00Z",
                        authors = listOf("Robert C. Martin"),
                        previewLink = "https://example.com/preview/clean-code"
                    )
                }
            }
        }
        io.ktor.http.HttpStatusCode.NotFound to {
            description = "Book not found"
        }
    }
}

/**
 * Documents: GET `/books/erroneous/{id}`.
 */
fun RouteConfig.erroneousBookDetailDoc() {
    summary = "Get erroneous book details"
    description = "Retrieve the full details of a specific erroneous book by its ID. Requires 'admin' role."
    tags = listOf("Books Lookup")
    request {
        pathParameter<String>("id") {
            description = "The unique ID of the erroneous book"
            example("Example ID") { value = "123e4567-e89b-12d3-a456-426614174000" }
        }
    }
    response {
        io.ktor.http.HttpStatusCode.OK to {
            description = "Successfully retrieved erroneous book details"
            body<ErroneousBookDto> {
                description = "The details of the erroneous book"
                example("Validation Failed Example") {
                    description = "Example of a validation failed book"
                    value = ValidationFailedDto(
                        id = "123e4567-e89b-12d3-a456-426614174000",
                        source = "SCRAP",
                        title = "Invalid Book Title",
                        price = 25.0f,
                        cover = "https://example.com/cover.jpg",
                        categories = listOf("Technology"),
                        description = "A great book but missing isbn",
                        isbn = "invalid-isbn",
                        createdAt = "2023-05-15T10:30:00Z",
                        updatedAt = "2023-05-15T10:30:00Z",
                        authors = listOf("John Doe"),
                        publishedDate = "2023",
                        pageCount = 300,
                        language = "en",
                        previewLink = "https://example.com/preview",
                        detailUrl = "https://example.com/detail",
                        errors = listOf(ErroneousBookErrorDto(type = "VALIDATION_ERROR", message = "ISBN format is incorrect"))
                    )
                }
                example("Page Parsing Error Example") {
                    description = "Example of a page parsing error book"
                    value = PageParsingErrorDto(
                        id = "223e4567-e89b-12d3-a456-426614174001",
                        source = "SCRAP",
                        title = "Unparseable Book",
                        price = 15.0f,
                        cover = "https://example.com/cover2.jpg",
                        categories = listOf("Science"),
                        description = "Another great book with unparseable fields",
                        isbn = "978-0132350884",
                        createdAt = "2023-05-16T11:30:00Z",
                        updatedAt = "2023-05-16T11:30:00Z",
                        authors = listOf("Jane Doe"),
                        publishedDate = "2022",
                        pageCount = 200,
                        language = "en",
                        previewLink = "https://example.com/preview2",
                        detailUrl = "https://example.com/detail2",
                        errors = listOf(ErroneousBookErrorDto(type = "PAGE_PARSING_ERROR", message = "Missing description element in DOM"))
                    )
                }
                example("Infrastructure Error Example") {
                    description = "Example of an infrastructure error book"
                    value = InfrastructureErrorDto(
                        id = "323e4567-e89b-12d3-a456-426614174002",
                        source = "API",
                        detailUrl = "https://example.com/detail3",
                        errors = listOf(ErroneousBookErrorDto(type = "INFRA_ERROR", message = "Timeout fetching details from remote API"))
                    )
                }
            }
        }
        io.ktor.http.HttpStatusCode.NotFound to {
            description = "Erroneous book not found"
        }
        io.ktor.http.HttpStatusCode.InternalServerError to {
            description = "Internal Server Error"
        }
    }
}
