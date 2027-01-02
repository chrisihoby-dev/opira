package org.opira.bookapi.application.adapters.inbound.routers.openapidocs

import io.github.smiley4.ktoropenapi.config.ResponsesConfig
import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.Conflict
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.ServiceUnavailable
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.EmailConflictDto
import org.opira.common.adapters.outbound.user.dtos.ProfileRepairResponse
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.adapters.outbound.user.dtos.UserSearchPagedResponse
import org.opira.common.adapters.outbound.user.dtos.UserSearchErrorDto

import io.ktor.http.HttpStatusCode.Companion.Forbidden
import org.opira.common.adapters.outbound.user.dtos.AdminUpdateUserPayload
import org.opira.common.adapters.outbound.user.dtos.UpdateNotificationSettingsPayload
import org.opira.common.adapters.outbound.user.dtos.UpdateProfilePayload
import org.opira.common.adapters.outbound.user.dtos.UserNotificationSettingsDto

private const val INTERNAL_SERVER_ERROR_EXAMPLE = "internal server error example"

/**
 * OpenAPI helper builders for documenting user query and registration endpoints.
 *
 * Functions in this file attach request/response schemas and realistic examples for:
 * - Authenticated user queries (by id, username, email, search)
 * - User registration payload and outcomes (success, validation errors)
 *
 * Only documentation is defined here – runtime logic lives in the corresponding routers.
 */
fun RouteConfig.searchUsersDoc() {
    tags = listOf("Users")
    summary = "Search users"
    description = "Retrieves a paginated list of users matching the search term."
    securitySchemeNames("JwtBearer")
    request {
        queryParameter<String>("term") {
            description = "The term to search for across user fields (username, email, name, etc.)"
            required = false
        }
        queryParameter<Int>("page") {
            description = "The page index to retrieve (0-based, defaults to 0)"
            required = false
        }
        queryParameter<Int>("size") {
            description = "The number of users per page (defaults to 10)"
            required = false
        }
    }
    response {
        OK to {
            description = "A paginated response containing matching users"
            body<UserSearchPagedResponse> {
                description = "The paginated user search result"
            }
        }
        InternalServerError to {
            description = "An error occurred during the search"
            body<UserSearchErrorDto> {
                description = "Error details"
            }
        }
        buildUnauthorizedPair()
        buildForbiddenPair()
    }
}

fun RouteConfig.userByIdDoc() {
    summary = "Get user by id"
    description = "Get user information by id."
    securitySchemeNames("JwtBearer")
    request {
        pathParameter<String>("userId") {
            description = "user id"
        }
    }
    response {
        buildOkPair()
        NotFound to {
            body<ApiError> {
                example("user id not found example") {
                    description = "User id not found"
                    value = ApiError(NotFound.value, listOf("User with id: xxxx not found"))
                }
            }
        }

        buildUnauthorizedPair()

        InternalServerError to {
            body<ApiError> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = ApiError(InternalServerError.value, listOf(INTERNAL_SERVER_ERROR))
                }
            }
        }
    }
}

/**
 * Documents: GET `/users/by-username/{username}`.
 */
fun RouteConfig.userByUsernameDoc() {
    summary = "Get user by username"
    description = "Get user information by username."
    securitySchemeNames("JwtBearer")
    request {
        pathParameter<String>("username") {
            description = "user name"
        }
    }
    response {
        buildOkPair()
        NotFound to {
            body<ApiError> {
                example("user name not found example") {
                    description = "User name not found"
                    value = ApiError(NotFound.value, listOf("User with username: xxxx not found"))
                }
            }
        }

        buildUnauthorizedPair()

        InternalServerError to {
            body<ApiError> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = ApiError(InternalServerError.value, listOf(INTERNAL_SERVER_ERROR))
                }
            }
        }
    }
}

/**
 * Documents: GET `/users/by-email/{email}`.
 */
fun RouteConfig.userByMailDoc() {
    summary = "Get user by mail"
    description = "Get user information by mail."
    securitySchemeNames("JwtBearer")
    request {
        pathParameter<String>("email") {
            description = "user mail"
        }
    }
    response {
        buildOkPair()
        NotFound to {
            body<ApiError> {
                example("user mail not found example") {
                    description = "User mail not found"
                    value = ApiError(NotFound.value, listOf("User with mail: xxxx not found"))
                }
            }
        }

        buildUnauthorizedPair()

        InternalServerError to {
            body<ApiError> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = INTERNAL_SERVER_ERROR
                    value = ApiError(InternalServerError.value, listOf(INTERNAL_SERVER_ERROR))
                }
            }
        }
    }
}

/**
 * Documents: POST `/auth/signup`.
 *
 * Describes the [RegistrationPayload] body and possible responses including validation errors.
 */
fun RouteConfig.registrationDoc() {
    summary = "User registration"
    description = "Save user information"
    securitySchemeNames("JwtBearer")
    request {
        body<RegistrationPayload> {
            description = "User registration information"
            example("user registration example") {
                description = "User registration content"
                value = RegistrationPayload(
                    username = "xxxx-user",
                    email = "xxxx-email.com",
                    userId = "xxxx-user-id",
                    password = "xxxx-password"
                )
            }
        }
    }
    response {
        OK to {
            description = "User creation success"
            body<ApiSignupSuccess> {
                example("user creation success example") {
                    description = "Creation success response. The account opens once its email is confirmed, if required"
                    value = ApiSignupSuccess("Client created successfully", emailConfirmationRequired = true)
                }
            }
        }
        BadRequest to {
            body<ApiFieldError> {
                example("validation error example") {
                    description = "Validation errors"
                    value = ApiFieldError(
                        code = BadRequest.value,
                        errorMessages = listOf("Validation failed"),
                        fieldErrors = mapOf(
                            "username" to listOf("User with user name xxxx-user already exists"),
                            "email" to listOf("User with email xxxx@email.com already exists")
                        )
                    )
                }
            }
        }
        tooManyAttempts()
        InternalServerError to {
            body<ApiError> {
                example(INTERNAL_SERVER_ERROR_EXAMPLE) {
                    description = "Internal server error"
                    value = ApiError(InternalServerError.value, listOf("Internal server error"))
                }
            }
        }
    }
}

/**
 * Adds a reusable 401 Unauthorized response using [ApiError].
 */
private fun ResponsesConfig.buildUnauthorizedPair() {
    Unauthorized to {
        body<ApiError> {
            example("invalid token example") {
                description = "Token is invalid or expired"
                value = ApiError(Unauthorized.value, listOf("Provided token is invalid or expired"))
            }
        }
    }
}

private const val USER_EXAMPLE_TIMESTAMP = "2025-03-17 18:52:50.159537 +00:00"

/**
 * Adds a reusable 200 OK response with a [UserDto] example payload.
 */
private fun ResponsesConfig.buildOkPair() {
    OK to {
        description = "User information"
        body<UserDto> {
            example("user found example") {
                description = "User information content"
                value = UserDto(
                    createdAt = USER_EXAMPLE_TIMESTAMP,
                    email = "xxxx@mail.com",
                    emailVerified = true,
                    firstName = "John",
                    lastIp = "127.0.0.1",
                    lastLogin = USER_EXAMPLE_TIMESTAMP,
                    name = "Connor",
                    username = "anti-terminator",
                    picture = null,
                    updatedAt = USER_EXAMPLE_TIMESTAMP,
                    userId = "123",
                    roles = listOf("user"),
                    phoneNumber = "123456789",
                    address = "123 Sky Net Lane"
                )
            }
        }
    }
}

/**
 * Documents: PUT `/users/update`.
 */
fun RouteConfig.userUpdateDoc() {
    summary = "Update user profile"
    description = "Updates the authenticated user's profile data. The email is not part of it: only an admin changes it."
    securitySchemeNames("JwtBearer")
    request {
        body<UpdateProfilePayload> {
            description = "Updated user information"
            example("user update example") {
                description = "User update content"
                value = UpdateProfilePayload(
                    username = "new-username",
                    lastName = "NewName",
                    firstName = "NewFirstName",
                    phoneNumber = "987654321",
                    address = "456 New Lane"
                )
            }
        }
    }
    response {
        buildOkPair()
        buildUnauthorizedPair()
        BadRequest to {
            body<ApiFieldError> {
                example("validation error example") {
                    description = "Validation errors"
                    value = ApiFieldError(
                        code = BadRequest.value,
                        errorMessages = listOf("Validation failed"),
                        fieldErrors = mapOf(
                            "USERNAME" to listOf("User name cannot be null, empty or blank"),
                            "EMAIL" to listOf("Invalid email format")
                        )
                    )
                }
            }
        }
        InternalServerError to {
            body<ApiError> {
                example(INTERNAL_SERVER_ERROR_ERROR) {
                    description = "Internal server error"
                    value = ApiError(InternalServerError.value, listOf("Internal server error"))
                }
            }
        }
    }
}

/**
 * Adds a reusable 403 Forbidden response using [ApiError].
 */
private fun ResponsesConfig.buildForbiddenPair() {
    Forbidden to {
        body<ApiError> {
            example("forbidden access example") {
                description = "User does not have the required role"
                value = ApiError(Forbidden.value, listOf("You do not have permission to perform this action"))
            }
        }
    }
}

/**
 * Documents: PUT `/admin/users/{userId}`.
 */
fun RouteConfig.adminUserUpdateDoc() {
    summary = "Admin update user details"
    description = "Updates an existing user's details by admin, including roles."
    securitySchemeNames("JwtBearer")
    request {
        pathParameter<String>("userId") {
            description = "The unique identifier of the user to update"
        }
        body<AdminUpdateUserPayload> {
            description = "Updated user information with roles"
            example("admin user update example") {
                description = "Admin user update content"
                value = AdminUpdateUserPayload(
                    username = "updated-username",
                    email = "updated-email@example.com",
                    lastName = "UpdatedName",
                    firstName = "UpdatedFirstName",
                    phoneNumber = "111222333",
                    address = "789 Admin Lane",
                    roles = listOf("user", "admin")
                )
            }
        }
    }
    response {
        buildOkPair()
        buildUnauthorizedPair()
        buildForbiddenPair()
        BadRequest to {
            body<ApiFieldError> {
                example("validation error example") {
                    description = "Validation errors"
                    value = ApiFieldError(
                        code = BadRequest.value,
                        errorMessages = listOf("Validation failed"),
                        fieldErrors = mapOf(
                            "USERNAME" to listOf("User name cannot be null, empty or blank")
                        )
                    )
                }
            }
        }
        InternalServerError to {
            body<ApiError> {
                example(INTERNAL_SERVER_ERROR_ERROR) {
                    description = "Internal server error"
                    value = ApiError(InternalServerError.value, listOf("Internal server error"))
                }
            }
        }
    }
}

private val emailConflictExample = EmailConflictDto(
    userId = "6f1c2f0e-6c1b-4a53-9a0e-2f3f1f0c9d11",
    email = "alex@example.com",
    heldByUserId = "0b7d8a52-3c1e-4c39-8d0a-5a6b7c8d9e0f",
    heldByUsername = "alex",
    holderHasAccount = false,
    since = "2026-12-31T12:00:00Z",
)

/**
 * Documents: POST `/admin/users/repair`.
 */
fun RouteConfig.repairProfilesDoc() {
    summary = "Repair the profiles now"
    description = "Compares the stored users with the accounts of the auth server and stores what a lost sign-in event left " +
        "behind. The same repair runs every minute."
    securitySchemeNames("JwtBearer")
    response {
        OK to {
            body<ProfileRepairResponse> {
                example("repair example") {
                    description = "One profile repaired, and one that a person must decide about"
                    value = ProfileRepairResponse(repaired = 1, failed = 0, conflicts = listOf(emailConflictExample))
                }
            }
        }
        buildUnauthorizedPair()
        buildForbiddenPair()
        ServiceUnavailable to {
            body<ApiError> {
                example("nothing compared example") {
                    description = "The auth server or the database did not answer"
                    value = ApiError(ServiceUnavailable.value, listOf("The profiles could not be compared with the accounts. Try again later."))
                }
            }
        }
    }
}

/**
 * Documents: GET `/admin/users/conflicts`.
 */
fun RouteConfig.emailConflictsDoc() {
    summary = "List the users no repair can store"
    description = "Users who sign in but have no profile, because another user's profile has the email of their account."
    securitySchemeNames("JwtBearer")
    response {
        OK to {
            body<List<EmailConflictDto>> {
                example("conflicts example") {
                    description = "One user whose email is on another profile"
                    value = listOf(emailConflictExample)
                }
            }
        }
        buildUnauthorizedPair()
        buildForbiddenPair()
    }
}

/**
 * Documents: PUT `/users/notifications/settings`.
 */
fun RouteConfig.updateNotificationSettingsDoc() {
    summary = "Update user notification settings"
    description = "Updates the authenticated user's push notification preferences and FCM token."
    securitySchemeNames("JwtBearer")
    request {
        body<UpdateNotificationSettingsPayload> {
            description = "Notification settings payload"
            example("update settings example") {
                description = "Enabling push notifications and updating the device token"
                value = UpdateNotificationSettingsPayload(
                    fcmToken = "dG5j...8xP",
                    isPushEnabled = true,
                    platform = "android"
                )
            }
        }
    }
    response {
        OK to {
            description = "Notification settings updated successfully"
            body<UserNotificationSettingsDto> {
                example("settings updated example") {
                    description = "The updated notification settings"
                    value = UserNotificationSettingsDto(
                        userId = "123",
                        fcmToken = "dG5j...8xP",
                        isPushEnabled = true,
                        platform = "android",
                        lastUpdated = 1716543210L
                    )
                }
            }
        }
        buildUnauthorizedPair()
        BadRequest to {
            description = "Invalid token provided"
            body<String> {
                example("invalid token example") {
                    value = "The provided FCM token is invalid."
                }
            }
        }
        Conflict to {
            description = "Other users kept registering the same device at the same moment"
            body<String> {
                example("device taken example") {
                    value = "This device was registered by someone else at the same moment. Try again."
                }
            }
        }
        InternalServerError to {
            body<ApiError> {
                example(INTERNAL_SERVER_ERROR_ERROR) {
                    description = "Internal server error"
                    value = ApiError(
                        code = InternalServerError.value,
                        errorMessages = listOf(element = "Database error occurred while saving settings.")
                    )
                }
            }
        }
    }
}

private const val INTERNAL_SERVER_ERROR_ERROR = "internal server error"

/**
 * Documents: GET `/users/notifications`.
 */
fun RouteConfig.getNotificationsDoc() {
    summary = "Get user notification history"
    description = "Retrieves a paginated list of notifications for the authenticated user."
    securitySchemeNames("JwtBearer")
    response {
        OK to {
            description = "Notification history retrieved successfully"
        }
        buildUnauthorizedPair()
    }
}

/**
 * Documents: PUT `/users/notifications/{notificationId}/read`.
 */
fun RouteConfig.markNotificationAsReadDoc() {
    summary = "Mark a notification as read"
    description = "Marks the specified notification as read."
    securitySchemeNames("JwtBearer")
    response {
        OK to {
            description = "Notification marked as read successfully"
        }
        buildUnauthorizedPair()
        NotFound to {
            description = "Notification not found"
        }
    }
}

/**
 * Documents: PUT `/users/notifications/read-all`.
 */
fun RouteConfig.markAllNotificationsAsReadDoc() {
    summary = "Mark all notifications as read"
    description = "Marks all notifications for the authenticated user as read."
    securitySchemeNames("JwtBearer")
    response {
        OK to {
            description = "All notifications marked as read successfully"
        }
        buildUnauthorizedPair()
    }
}
