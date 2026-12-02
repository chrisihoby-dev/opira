package org.opira.bookapi.application.adapters.outbound.auth

import arrow.core.raise.catch
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.exceptions.NotFoundRestException
import io.ktor.util.logging.error
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.UserEntity
import org.slf4j.LoggerFactory.getLogger

/**
 * Outbound adapter delegating user sign-up to Supabase Admin API.
 *
 * Provides a minimal abstraction returning domain-level signup responses
 * ([SignupSuccess] or [SignupError]) while confirming the email immediately.
 */
class SupabaseAuthRepository(private val supabase: SupabaseClient) {
    private val logger = getLogger(SupabaseAuthRepository::class.java)

    /**
     * Creates a user with [email], [password] and [roles] using Supabase Admin endpoints.
     *
     * On success, marks the email as confirmed and returns [SignupSuccess]; otherwise wraps
     * the error message into [SignupError].
     */
    suspend fun signUp(email: String, username: String, password: String, roles: List<String>): SignupBaseResponse =
        catch({
            val createdUser = supabase.auth.admin.createUserWithEmail {
                this.email = email
                this.password = password
                appMetadata = buildJsonObject {
                    putJsonArray("roles") {
                        roles.forEach { add(it) }
                    }
                }
                userMetadata = buildJsonObject {
                    put("username", username)
                }
            }
            supabase.auth.admin.updateUserById(createdUser.id) {
                emailConfirm = true
            }
            SignupSuccess(createdUser.id, email)
        }) { error ->
            SignupError(listOf(error.message ?: "Unknown error"))
        }

    /**
     * Updates an existing user's data in Supabase unconditionally.
     */
    suspend fun saveUser(user: UserEntity): RegistrationResponse =
        catch({
            val userId = user.userId ?: throw IllegalArgumentException("User ID is required for update")
            supabase.auth.admin.updateUserById(userId) {
                email = user.email
                userMetadata = buildUserJsonObject(user)
                appMetadata = buildJsonObject {
                    putJsonArray("roles") {
                        user.roles.forEach { add(it) }
                    }
                }
            }
            user
        }) { exception ->
            logger.error(exception)
            RegistrationError(listOf(exception.message ?: "Unknown error when updating Supabase user"))
        }

    private fun buildUserJsonObject(newUser: UserEntity): JsonObject = buildJsonObject {
        put("username", newUser.username.orEmpty())
        put("first_name", newUser.firstName.orEmpty())
        put("last_name", newUser.lastName.orEmpty())
        put("phone_number", newUser.phoneNumber.orEmpty())
        put("address", newUser.address.orEmpty())
        put("picture", newUser.picture.orEmpty())
    }

    /**
     * Whether the auth server holds an account with this [id]: `false` when it answers "user not found", `null` when it
     * cannot tell (unreachable, or another error), so a failed check is never mistaken for a missing account.
     */
    suspend fun authAccountExists(id: String): Boolean? =
        catch({
            supabase.auth.admin.retrieveUserById(id)
            true
        }) { error ->
            when {
                error is AuthRestException && error.errorCode == AuthErrorCode.UserNotFound -> false
                error is NotFoundRestException -> false
                else -> {
                    logger.debug("Could not check the auth account '{}': {}", id, error.message)
                    null
                }
            }
        }

    suspend fun deleteUserById(id: String) {
        runCatching {
            supabase.auth.admin.deleteUser(id)
        }.onFailure {
            logger.error(it.message ?: "Error occurs when deleting user id : $id")
        }
    }
}
