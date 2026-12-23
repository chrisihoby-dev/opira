package org.opira.bookapi.application.adapters.inbound.auth.router

import io.ktor.http.HttpStatusCode.Companion.BadRequest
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
 * Registers webhook endpoints for syncing users from Supabase Auth to MongoDB.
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
                if (isStandardEmailProvider(payload)) {
                    call.respond(OK, "Ignoring non-SSO event")
                    return@post
                }

                authenticationService.processAuthSync(payload)
                call.respond(OK, "Webhook processed successfully")
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                webhookLogger.error("An auth webhook could not be processed", e)
                call.respond(BadRequest, "Failed to process webhook")
            }
        }
    }
}

private fun isStandardEmailProvider(payload: SupabaseWebhookPayload): Boolean {
    val appMetaData = payload.record?.rawAppMetaData ?: return false

    val providers = appMetaData[PROVIDERS_KEY]?.jsonArray?.map { it.jsonPrimitive.content }
    return if (!providers.isNullOrEmpty()) {
        providers.all { it == EMAIL_PROVIDER }
    } else {
        appMetaData[PROVIDER_KEY]?.jsonPrimitive?.content == EMAIL_PROVIDER
    }
}
