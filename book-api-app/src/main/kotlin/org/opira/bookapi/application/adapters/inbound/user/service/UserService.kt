package org.opira.bookapi.application.adapters.inbound.user.service

import org.opira.bookapi.application.adapters.inbound.user.service.mappers.userResultToUserSearchResponse
import org.opira.bookapi.application.adapters.inbound.user.service.mappers.toApiBaseResponse
import org.opira.common.adapters.outbound.user.dtos.AdminUpdateUserPayload
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSingleResponse
import org.opira.common.adapters.outbound.user.dtos.UpdateProfilePayload
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.adapters.outbound.user.dtos.UserSearchResponse
import org.opira.user.application.ports.inbound.auth.UserUpdateUseCase
import org.opira.user.application.ports.inbound.notification.NotifyUserUseCase
import org.opira.user.application.ports.inbound.notification.invoke
import org.opira.user.application.usecase.search.SearchUsersUseCase
import org.opira.user.application.usecase.search.UserSearchUseCase
import org.opira.user.domain.core.UserUpdateError
import org.opira.user.domain.core.UserUpdateSuccess
import org.opira.user.domain.core.StandardUpdateUserCommand

private const val HTTP_BAD_REQUEST_CODE = 400
private const val ADMIN_UPDATE_NOTIFICATION_MSG = "Your profile was updated by an administrator."
private const val LOAD_TEST_ADMIN_UPDATE_NOTIFICATION_MSG = "[LOAD_TEST] Your profile was updated by an administrator."

/**
 * Inbound service exposing user-related queries and updates using domain use cases.
 */
class UserService(
    private val userSearchUseCase: UserSearchUseCase,
    private val searchUsersUseCase: SearchUsersUseCase,
    private val userUpdateUseCase: UserUpdateUseCase,
    private val notifyUserUseCase: NotifyUserUseCase
) {

    /**
     * Searches for users based on a [searchTerm].
     */
    suspend fun searchUsers(searchTerm: String, page: Int = 0, pageSize: Int = 10): UserSearchResponse =
        userResultToUserSearchResponse(searchUsersUseCase.execute(searchTerm, page, pageSize))

    /**
     * Retrieves a user by [userId].
     */
    suspend fun getClientByUserId(userId: String): ApiSingleResponse =
        userSearchUseCase.findUserById(userId).toApiBaseResponse(userId)

    /**
     * Retrieves a user by e-mail address [email].
     */
    suspend fun getClientByEmail(email: String): ApiSingleResponse =
        userSearchUseCase.findUserByEmail(email).toApiBaseResponse(email)

    /**
     * Retrieves a user by [username].
     */
    suspend fun getClientByUsername(username: String): ApiSingleResponse =
        userSearchUseCase.findUserByUsername(username).toApiBaseResponse(username)

    /**
     * Updates an existing user's profile. Roles and the email are strictly excluded: only an admin changes those.
     */
    suspend fun updateClientProfile(userId: String, payload: UpdateProfilePayload): ApiSingleResponse {
        val validationData = StandardUpdateUserCommand(
            userId = userId,
            username = payload.username,
            lastName = payload.lastName,
            firstName = payload.firstName,
            phoneNumber = payload.phoneNumber,
            address = payload.address,
            picture = payload.picture,
            roles = null
        )

        return processUserUpdate(validationData)
    }

    /**
     * Updates an existing user's details, including sensitive fields like roles.
     */
    suspend fun updateClientByAdmin(
        userId: String,
        payload: AdminUpdateUserPayload,
        isLoadTest: Boolean = false
    ): ApiSingleResponse {
        val validationData = StandardUpdateUserCommand(
            userId = userId,
            username = payload.username,
            email = payload.email,
            lastName = payload.lastName,
            firstName = payload.firstName,
            phoneNumber = payload.phoneNumber,
            address = payload.address,
            picture = payload.picture,
            roles = payload.roles
        )

        val result = processUserUpdate(validationData)
        if (result is UserDto) {
            val message = if (isLoadTest) {
                LOAD_TEST_ADMIN_UPDATE_NOTIFICATION_MSG
            } else {
                ADMIN_UPDATE_NOTIFICATION_MSG
            }
            notifyUserUseCase(userId, message)
        }
        return result
    }

    private suspend fun processUserUpdate(validationData: StandardUpdateUserCommand): ApiSingleResponse {
        return when (val response = userUpdateUseCase(validationData)) {
            is UserUpdateSuccess -> UserDto(
                userId = response.user.userId,
                username = response.user.username,
                email = response.user.email.value,
                firstName = response.user.firstName,
                name = response.user.lastName,
                phoneNumber = response.user.phoneNumber,
                address = response.user.address,
                picture = response.user.picture,
                roles = response.user.roles
            )

            is UserUpdateError -> ApiFieldError(
                code = HTTP_BAD_REQUEST_CODE,
                errorMessages = response.messageErrors,
                fieldErrors = response.fieldErrors.mapKeys { it.key.name }
            )
        }
    }
}
