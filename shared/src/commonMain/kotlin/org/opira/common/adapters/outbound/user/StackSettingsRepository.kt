package org.opira.common.adapters.outbound.user

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.seconds

private val LOOKUP_TIMEOUT = 3.seconds

/** The part of the stack's `/config.json` that the app reads; the web app reads the rest. */
@Serializable
private data class StackSettings(val mailCatcherUrl: String? = null)

/**
 * Reads what the stack says about itself in `/config.json`, served at [stackUrl], the address the app signs in through.
 * Asking the stack, rather than a setting of the build, keeps the app right when the stack's mail server changes.
 */
class StackSettingsRepository(
    private val httpClient: HttpClient,
    private val stackUrl: String,
) {
    private val logger = Logger.withTag("StackSettingsRepository")

    /**
     * The address where the stack shows the mails it keeps, or `null` when it sends them. Also `null` when there is no
     * clear answer in time: a hosted auth server has no such file, and an accepted sign-up must not fail for this.
     */
    suspend fun findMailCatcher(): String? = catch({
        withTimeoutOrNull(LOOKUP_TIMEOUT) {
            val response = httpClient.get("${stackUrl.trimEnd('/')}/config.json")
            if (response.status.isSuccess()) response.body<StackSettings>().mailCatcherUrl?.takeIf(::isWebAddress) else null
        }
    }) { exception ->
        logger.w(exception) { "The stack does not say where its mails go" }
        null
    }

    private fun isWebAddress(address: String) = address.startsWith("http://") || address.startsWith("https://")
}
