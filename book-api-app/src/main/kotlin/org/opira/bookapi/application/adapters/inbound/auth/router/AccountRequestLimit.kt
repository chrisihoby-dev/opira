package org.opira.bookapi.application.adapters.inbound.auth.router

import arrow.core.raise.catch
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode.Companion.TooManyRequests
import io.ktor.http.content.TextContent
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.routing.Route
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.config.apiJsonConfig

private val ACCOUNT_REQUESTS = RateLimitName("account-requests")
private const val CLIENT_ADDRESS_HEADER = "X-Real-IP"
internal const val TOO_MANY_ATTEMPTS = "Too many attempts. Wait a minute, then try again."

/**
 * Sets what one address may ask of the routes under [limitedPerAddress]: [requestsPerMinute], counted by each running
 * instance on its own. The web container has the same limit (`webApp/nginx.conf`); this one also covers the clients
 * that call the API directly, such as the mobile app.
 *
 * @param trustedProxy host name of the reverse proxy in front of the API, blank for none. Everything it passes on comes
 * from its own address, so for this one caller the address it reports is counted instead. Anyone else can write that
 * header too, and is not believed.
 */
internal fun Application.configureAccountRequestLimit(requestsPerMinute: Int, trustedProxy: String) {
    install(RateLimit) {
        register(ACCOUNT_REQUESTS) {
            rateLimiter(limit = requestsPerMinute, refillPeriod = 1.minutes)
            requestKey { call -> call.countedAddress(trustedProxy) }
        }
    }
}

/** Counts every request to [routes] against the caller's allowance, and answers 429 once it is used up. */
internal fun Route.limitedPerAddress(routes: Route.() -> Unit) {
    rateLimit(ACCOUNT_REQUESTS) {
        install(TooManyAttemptsBody)
        routes()
    }
}

/** The limiter refuses with a bare status; the clients read an [ApiError], as for any other refusal of the API. */
private val TooManyAttemptsBody = createRouteScopedPlugin("TooManyAttemptsBody") {
    onCallRespond { _, body ->
        if (body == TooManyRequests) {
            val error = apiJsonConfig.encodeToString(ApiError(TooManyRequests.value, listOf(TOO_MANY_ATTEMPTS)))
            transformBody { TextContent(error, ContentType.Application.Json, TooManyRequests) }
        }
    }
}

private suspend fun ApplicationCall.countedAddress(trustedProxy: String): String {
    val caller = request.local.remoteAddress
    val reported = request.headers[CLIENT_ADDRESS_HEADER]
    return if (reported != null && trustedProxy.isNotBlank() && isAddressOf(trustedProxy, caller)) reported else caller
}

/** Asked again for each request (the JVM keeps the answer for a short time): a recreated container has a new address. */
private suspend fun isAddressOf(
    host: String,
    address: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): Boolean = withContext(dispatcher) {
    catch<UnknownHostException, Boolean>({ InetAddress.getByName(address) in InetAddress.getAllByName(host) }) { false }
}
