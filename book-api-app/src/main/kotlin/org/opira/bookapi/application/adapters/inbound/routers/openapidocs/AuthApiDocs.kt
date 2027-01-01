package org.opira.bookapi.application.adapters.inbound.routers.openapidocs

import io.github.smiley4.ktoropenapi.config.ResponsesConfig
import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.TooManyRequests
import org.opira.bookapi.application.adapters.inbound.auth.router.TOO_MANY_ATTEMPTS
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess

/**
 * OpenAPI helper builders for documenting authentication discovery endpoints.
 *
 * Functions in this file attach request/response schemas and examples to routes that
 * check for user existence by mail or username. Only documentation is defined here.
 */
const val INTERNAL_SERVER_ERROR = "Internal server error"

/** The 429 of the routes that count requests per address: the two checks below and the sign-up. */
internal fun ResponsesConfig.tooManyAttempts() {
    TooManyRequests to {
        description = "Too many requests from this address; the Retry-After header says how long to wait"
        body<ApiError> {
            example("too many attempts example") {
                value = ApiError(TooManyRequests.value, listOf(TOO_MANY_ATTEMPTS))
            }
        }
    }
}

/**
 * Helper to avoid duplication of standard responses for user-existence checks.
 *
 * Builds: 200 OK with [ApiSuccess], 404 NotFound, 429 TooManyRequests and 500 InternalServerError with [ApiError].
 */
private fun RouteConfig.userCheckResponses(
    successMessage: String,
    notFoundMessage: String
) {
    response {
        OK to {
            description = "User information"
            body<ApiSuccess> {
                example("user found example") {
                    description = "User information content"
                    value = ApiSuccess(successMessage)
                }
            }
        }
        NotFound to {
            body<ApiError> {
                example("user not found example") {
                    description = "User not found"
                    value = ApiError(NotFound.value, listOf(notFoundMessage))
                }
            }
        }
        tooManyAttempts()
        InternalServerError to {
            body<ApiError> {
                example("internal server error example") {
                    description = INTERNAL_SERVER_ERROR
                    value = ApiError(InternalServerError.value, listOf(INTERNAL_SERVER_ERROR))
                }
            }
        }
    }
}

/**
 * Documents: GET `/auth/mail-check/{email}`.
 *
 * Path parameter `email` identifies the email to check. Responds with [ApiSuccess] if found,
 * otherwise with [ApiError] using 404 or 500 in error conditions.
 */
fun RouteConfig.mailCheckDoc() {
    summary = "Check user existence by mail"
    description = "Check user existence by mail"
    request {
        pathParameter<String>("email") {
            description = "user mail"
        }
    }
    userCheckResponses(
        successMessage = "User with mail: xxxx@email.com exists",
        notFoundMessage = "User with mail: xxxx@email.com not found"
    )
}

/**
 * Documents: GET `/auth/username-check/{username}`.
 *
 * Path parameter `username` identifies the username to check. Responds with [ApiSuccess] if found,
 * otherwise with [ApiError] using 404 or 500 in error conditions.
 */
fun RouteConfig.usernameCheckDoc() {
    summary = "Check user existence by username"
    description = "Check user existence by username"
    request {
        pathParameter<String>("username") {
            description = "user name"
        }
    }
    userCheckResponses(
        successMessage = "User with username: xxxx-user exists",
        notFoundMessage = "User with username: xxxx-user not found"
    )
}

/**
 * Documents: POST `/auth/logout`.
 *
 * Invalidates the currently authenticated session by revoking the presented JWT.
 */
fun RouteConfig.logoutDoc() {
    summary = "Logout user"
    description = "Revokes the active JWT access token to invalidate the session"
    response {
        OK to {
            description = "Logged out successfully"
            body<ApiSuccess> {
                example("logout success example") {
                    description = "Successful logout response"
                    value = ApiSuccess("Logged out successfully")
                }
            }
        }
        BadRequest to {
            body<ApiError> {
                example("logout error example") {
                    description = "Bad request or missing authorization"
                    value = ApiError(BadRequest.value, listOf("Missing authorization token"))
                }
            }
        }
    }
}

