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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.opira.bookapi.application.adapters.inbound.auth.dtos.SupabaseAuthRecord
import org.opira.bookapi.application.adapters.inbound.auth.dtos.SupabaseWebhookPayload
import org.opira.bookapi.application.adapters.inbound.auth.service.AuthenticationService
import org.opira.common.utils.constantTimeEquals
import org.slf4j.LoggerFactory

private val webhookLogger = LoggerFactory.getLogger("AuthWebhook")

private const val WEBHOOK_SECRET_HEADER = "X-Webhook-Secret"
private const val EMAIL_PROVIDER = "email"
private const val PROVIDER_KEY = "provider"
private const val PROVIDERS_KEY = "providers"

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
                val payload = call.receive<SupabaseWebhookPayload>()
                val confirmed = payload.record?.takeIf { it.provesItsEmail() }
                val saved = when {
                    !isStandardEmailProvider(payload) -> authenticationService.processAuthSync(payload)
                    confirmed != null -> authenticationService.recordConfirmedEmail(confirmed.id)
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

/** A confirmed email belongs to its user only if a link was mailed: auto-confirm confirms addresses nobody checked. */
private fun SupabaseAuthRecord.provesItsEmail(): Boolean =
    !emailConfirmedAt.isNullOrBlank() && !confirmationSentAt.isNullOrBlank()

private fun isStandardEmailProvider(payload: SupabaseWebhookPayload): Boolean {
    val appMetaData = payload.record?.rawAppMetaData ?: return false

    val providers = appMetaData[PROVIDERS_KEY]?.jsonArray?.map { it.jsonPrimitive.content }
    return if (!providers.isNullOrEmpty()) {
        providers.all { it == EMAIL_PROVIDER }
    } else {
        appMetaData[PROVIDER_KEY]?.jsonPrimitive?.content == EMAIL_PROVIDER
    }
}
