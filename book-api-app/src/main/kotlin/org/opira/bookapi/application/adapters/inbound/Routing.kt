package org.opira.bookapi.application.adapters.inbound

import io.github.smiley4.ktoropenapi.openApi
import io.github.smiley4.ktoropenapi.route
import io.github.smiley4.ktorredoc.redoc
import io.github.smiley4.ktorswaggerui.swaggerUI
import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.routing.routing
import io.ktor.server.routing.route
import org.opira.bookapi.application.adapters.inbound.auth.router.authWebhookRouting
import org.opira.bookapi.application.adapters.inbound.auth.router.authRouting
import org.opira.bookapi.application.adapters.inbound.auth.service.AuthenticationService
import org.opira.bookapi.application.adapters.inbound.book.router.bookRegistrationRoutes
import org.opira.bookapi.application.adapters.inbound.book.router.bookSearchRoutes
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.bookapi.application.adapters.inbound.book.service.BookCoverService
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.collection.router.bookProcessingRoutes
import org.opira.bookapi.application.adapters.inbound.collection.service.IntegrationProcessService
import org.opira.bookapi.application.adapters.inbound.errorFixer.router.bookErrorsHandlingRoutes
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.BookErrorFixService
import org.opira.bookapi.application.adapters.inbound.notification.router.notificationRouting
import org.opira.bookapi.application.adapters.inbound.notification.service.NotificationHistoryService
import org.opira.bookapi.application.adapters.inbound.user.router.userRouting
import org.opira.bookapi.application.adapters.inbound.user.service.ProfileRepairService
import org.opira.bookapi.application.adapters.inbound.user.service.UserService
import org.opira.bookapi.application.adapters.websocket.NotificationSessionRegisterer
import org.opira.bookapi.application.adapters.websocket.NotificationSessionUnregisterer
import org.opira.common.ktor.requiredSecret
import org.opira.user.application.ports.outbound.notification.UserPresenceTracker
import org.opira.user.application.ports.inbound.notification.SaveNotificationSettingsUseCase
import org.opira.user.application.usecase.search.UserSearchUseCase

private const val API_ENDPOINT_JSON = "/api.json"

/**
 * Registers API documentation UIs and all feature-specific route groups.
 *
 * - Serves raw OpenAPI JSON at [API_ENDPOINT_JSON]
 * - Exposes Swagger UI under `/swagger` and Redoc under `/redoc`
 * - Wires sub-route groups for processing, search, users, errors handling, registration, and notifications
 */
fun Application.configureCollectProcessApiRouting() {
    routing {
        route(API_ENDPOINT_JSON) { openApi() }
        route("/swagger") { swaggerUI(API_ENDPOINT_JSON) }
        route("/redoc") { redoc(API_ENDPOINT_JSON) }
    }
    configureBookProcessingRouting()
    configureBookSearchRouting()
    configureUserApiRouting()
    configureBookErrorsHandlingRouting()
    configureBookRegistrationRouting()
    configureNotificationRouting()
}

/**
 * Registers notification route groups.
 */
fun Application.configureNotificationRouting() {
    val registerer: NotificationSessionRegisterer by dependencies
    val unregisterer: NotificationSessionUnregisterer by dependencies
    val presenceTracker: UserPresenceTracker by dependencies

    routing {
        route({
            tags = listOf("Notification API")
            description = "Endpoints for real-time notifications"
        }) {
            notificationRouting(registerer, unregisterer, presenceTracker)
        }
    }
}

/**
 * Registers user and authentication route groups with tags used by the OpenAPI generator.
 */
fun Application.configureUserApiRouting() {
    val userService: UserService by dependencies
    val profileRepairService: ProfileRepairService by dependencies
    val notificationSettingsUseCase: SaveNotificationSettingsUseCase by dependencies
    val notificationHistoryService: NotificationHistoryService by dependencies
    val userSearchUseCase: UserSearchUseCase by dependencies
    val authenticationService: AuthenticationService by dependencies
    val webhookSecret = environment.config.requiredSecret("supabase.webhookSecret", "SUPABASE_WEBHOOK_SECRET")

    routing {
        route({
            tags = listOf("Users API")
            description = "Endpoints for handling users"
        }) {
            userRouting(userService, profileRepairService, notificationSettingsUseCase, notificationHistoryService)
        }
        route({
            tags = listOf("Authentication infos API")
            description = "Endpoints for getting authentication infos"
        }) {
            authRouting(userSearchUseCase, authenticationService)
        }
        route({
            tags = listOf("Authentication Webhook API")
            description = "Endpoints for syncing Supabase users"
        }) {
            authWebhookRouting(webhookSecret, authenticationService)
        }
    }
}

/**
 * Registers routes that orchestrate background processing and integration workflows
 * for books (e.g., API ingestion and scraped books integration).
 */
fun Application.configureBookProcessingRouting() {
    val integrationProcessService: IntegrationProcessService by dependencies
    routing {
        route({
            tags = listOf("Book Processing API")
            description = "Endpoints for processing scraped books"
        }) {
            bookProcessingRoutes(integrationProcessService)
        }
    }
}

/**
 * Registers book search routes (valid and erroneous books) with descriptive tags.
 */
fun Application.configureBookSearchRouting() {
    val bookSearchService: BookSearchService by dependencies
    routing {
        route({
            tags = listOf("Book Search API")
            description = "Endpoints for searching books"
        }) {
            bookSearchRoutes(bookSearchService)
        }
    }
}

/**
 * Registers error-handling routes dedicated to diagnosing and fixing book data issues.
 */
fun Application.configureBookErrorsHandlingRouting() {
    val bookErrorFixService: BookErrorFixService by dependencies
    routing {
        route({
            tags = listOf("Book Errors Handling API")
            description = "Endpoints for handling book errors"
        }) {
            bookErrorsHandlingRoutes(bookErrorFixService)
        }
    }
}

/**
 * Registers book registration routes with descriptive tags.
 */
fun Application.configureBookRegistrationRouting() {
    val booksRegistrationService: BooksRegistrationService by dependencies
    val bookCoverService: BookCoverService by dependencies
    routing {
        route({
            tags = listOf("Book Registration API")
            description = "Endpoints for registering single books and storing their covers"
        }) {
            bookRegistrationRoutes(booksRegistrationService, bookCoverService)
        }
    }
}
