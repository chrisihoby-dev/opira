package org.opira.bookapi.application.adapters.inbound.auth.router

import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlin.coroutines.cancellation.CancellationException
import org.opira.bookapi.application.adapters.auth.authAccountOf
import org.opira.bookapi.application.adapters.inbound.auth.dtos.SupabaseAuthRecord
import org.opira.bookapi.application.adapters.inbound.auth.dtos.SupabaseWebhookPayload
import org.opira.bookapi.application.adapters.inbound.auth.service.AuthenticationService
import org.opira.common.utils.constantTimeEquals
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.Email
import org.slf4j.LoggerFactory

private val webhookLogger = LoggerFactory.getLogger("AuthWebhook")

private const val WEBHOOK_SECRET_HEADER = "X-Webhook-Secret"

/**
 * Registers webhook endpoints for syncing users from Supabase Auth to MongoDB: users who sign in through a provider are
 * copied, and an account made by email, which the sign-up already stored, is only marked verified once confirmed. A user
 * that could not be saved is answered with a 500; the auth server does not send the event again.
 */
fun Route.authWebhookRouting(
    webhookSecret: String,
    authenticationService: AuthenticationService
) {
    route("/api/v1/webhooks") {
        post("/auth-sync") {
            val secretHeader = call.request.header(WEBHOOK_SECRET_HEADER)
            if (!constantTimeEquals(secretHeader, webhookSecret)) {
                call.respond(Unauthorized, "Invalid webhook secret")
                return@post
            }

            try {
                (val type, val record) = call.receive<SupabaseWebhookPayload>()
                val account = record?.toAuthAccount()
                val saved = when {
                    account == null -> true
                    account.fromProvider -> authenticationService.processAuthSync(type, account)
                    account.emailVerified -> authenticationService.recordConfirmedEmail(account.userId)
                    else -> {
                        call.respond(OK, "Ignoring non-SSO event")
                        return@post
                    }
                }
                if (saved) {
                    call.respond(OK, "Webhook processed successfully")
                } else {
                    call.respond(InternalServerError, "The user could not be saved")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                webhookLogger.error("An auth webhook could not be processed", e)
                call.respond(BadRequest, "Failed to process webhook")
            }
        }
    }
}

private fun SupabaseAuthRecord.toAuthAccount(): AuthAccount? = Email.of(email)?.let {
    authAccountOf(
        userId = id,
        email = it,
        emailConfirmed = !emailConfirmedAt.isNullOrBlank(),
        confirmationMailed = !confirmationSentAt.isNullOrBlank(),
        appMetadata = rawAppMetaData,
        userMetadata = rawUserMetaData,
    )
}
