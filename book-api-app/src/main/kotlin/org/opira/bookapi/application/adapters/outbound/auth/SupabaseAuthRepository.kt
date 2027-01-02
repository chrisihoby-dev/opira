package org.opira.bookapi.application.adapters.outbound.auth

import arrow.core.raise.catch
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.exceptions.NotFoundRestException
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.util.logging.error
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.opira.bookapi.application.adapters.auth.authAccountOf
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserSaved
import org.slf4j.LoggerFactory.getLogger

private const val ACCOUNTS_PER_PAGE = 1000

/**
 * Outbound adapter delegating user sign-up to Supabase Admin API.
 *
 * Provides a minimal abstraction returning domain-level signup responses ([SignupSuccess] or [SignupError]).
 *
 * @property autoConfirmEmail whether a sign-up counts as confirmed at once, without a mail. It must say the same as the
 * auth server's own setting, and be off when Google sign-in is on: the auth server links a Google sign-in to the account
 * that has the same email, so an address nobody proved is theirs would give the account away.
 */
class SupabaseAuthRepository(
    private val supabase: SupabaseClient,
    private val autoConfirmEmail: Boolean,
) {
    private val logger = getLogger(SupabaseAuthRepository::class.java)

    /**
     * Creates the account of someone signing up. Unless [autoConfirmEmail] is on, the auth server then mails them a link
     * and the account opens only once they follow it.
     */
    suspend fun signUp(email: Email, username: String, password: String, roles: List<String>): SignupBaseResponse =
        when (val created = createAccount(email, username, password, roles, confirmed = autoConfirmEmail)) {
            is SignupSuccess if !autoConfirmEmail -> {
                mailConfirmationLink(email)
                created.copy(emailConfirmationRequired = true)
            }
            else -> created
        }

    /** Creates an account the operator vouches for, such as the bootstrap admin: confirmed at once, without a mail. */
    suspend fun createConfirmedAccount(
        email: Email,
        username: String,
        password: String,
        roles: List<String>
    ): SignupBaseResponse = createAccount(email, username, password, roles, confirmed = true)

    /** An account created through the admin endpoints gets no mail by itself, so its first one is asked for here. */
    private suspend fun mailConfirmationLink(email: Email) =
        catch({ supabase.auth.resendEmail(OtpType.Email.SIGNUP, email.value) }) { error ->
            // The account stands, unconfirmed: its owner can ask for the mail again on the login page.
            logger.warn("The confirmation mail of a new account could not be sent: {}", error.message)
        }

    private suspend fun createAccount(
        email: Email,
        username: String,
        password: String,
        roles: List<String>,
        confirmed: Boolean
    ): SignupBaseResponse =
        catch({
            val createdUser = supabase.auth.admin.createUserWithEmail {
                this.email = email.value
                this.password = password
                autoConfirm = confirmed
                appMetadata = buildJsonObject {
                    putJsonArray("roles") {
                        roles.forEach { add(it) }
                    }
                }
                userMetadata = buildJsonObject {
                    put("username", username)
                }
            }
            SignupSuccess(createdUser.id, email)
        }) { error ->
            logger.error("The auth server did not create an account", error)
            SignupError(listOf(error.refusalOr("The account could not be created. Try again later.")))
        }

    /**
     * Updates an existing user's data in Supabase unconditionally.
     */
    suspend fun saveUser(user: UserEntity): RegistrationResponse =
        catch({
            val userId = user.userId ?: throw IllegalArgumentException("User ID is required for update")
            supabase.auth.admin.updateUserById(userId) {
                email = user.email.value
                userMetadata = buildUserJsonObject(user)
                appMetadata = buildJsonObject {
                    putJsonArray("roles") {
                        user.roles.forEach { add(it) }
                    }
                }
            }
            UserSaved
        }) { exception ->
            logger.error(exception)
            RegistrationError(listOf(exception.refusalOr("The account could not be updated. Try again later.")))
        }

    /**
     * The reason the auth server gives for a refusal, such as an address already used, or [otherwise] when it failed or could
     * not be reached. Never the message of the exception: it also holds the internal address and the request.
     */
    private fun Throwable.refusalOr(otherwise: String): String =
        if (this is AuthRestException && statusCode < InternalServerError.value) errorDescription else otherwise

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

    /**
     * Reads every account that has an email, page by page. Throws when a page cannot be read: a list that stops halfway would
     * look like accounts that do not exist. Someone who signs up meanwhile moves the pages, so an account can be read twice.
     */
    suspend fun fetchAccounts(): List<AuthAccount> {
        val accounts = mutableListOf<UserInfo>()
        do {
            val page = supabase.auth.admin.retrieveUsers(page = accounts.size / ACCOUNTS_PER_PAGE + 1, perPage = ACCOUNTS_PER_PAGE)
            accounts += page
        } while (page.size == ACCOUNTS_PER_PAGE)
        return accounts.distinctBy { it.id }.mapNotNull { it.toAuthAccount() }
    }

    suspend fun deleteUserById(id: String) {
        catch({
            supabase.auth.admin.deleteUser(id)
        }) {
            logger.error(it.message ?: "Error occurs when deleting user id : $id")
        }
    }
}

private fun UserInfo.toAuthAccount(): AuthAccount? = Email.of(email)?.let {
    authAccountOf(
        userId = id,
        email = it,
        emailConfirmed = emailConfirmedAt != null,
        confirmationMailed = confirmationSentAt != null,
        appMetadata = appMetadata,
        userMetadata = userMetadata,
        updatedAt = updatedAt,
    )
}
