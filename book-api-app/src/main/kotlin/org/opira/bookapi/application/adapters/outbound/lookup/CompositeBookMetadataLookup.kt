package org.opira.bookapi.application.adapters.outbound.lookup

import io.ktor.client.HttpClient
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult
import org.slf4j.LoggerFactory

/**
 * Asks every source at the same time, so the slowest one sets the latency instead of their sum. A source that
 * fails or exceeds [timeout] becomes a warning and never fails the fix. Cancellation is never swallowed.
 *
 * Logs and warnings carry the source name and, for HTTP errors, the status, but never the exception text (a request
 * URL can hold an API key).
 */
internal class CompositeBookMetadataLookup(
    private val sources: List<Pair<String, BookMetadataLookup>>,
    private val timeout: Duration,
    private val ownedClient: HttpClient? = null,
) : BookMetadataLookup, AutoCloseable {
    private val logger = LoggerFactory.getLogger(CompositeBookMetadataLookup::class.java)

    override suspend fun invoke(query: LookupQuery): LookupResult {
        val results = coroutineScope {
            sources.map { (name, source) -> async { ask(name, source, query) } }.awaitAll()
        }
        return LookupResult(results.flatMap { it.candidates }, results.flatMap { it.warnings })
    }

    private suspend fun ask(name: String, source: BookMetadataLookup, query: LookupQuery): LookupResult {
        val unavailable = LookupResult(warnings = listOf("$name is unavailable; this proposal does not use it."))
        return try {
            withTimeoutOrNull(timeout) { source(query) }
                ?: unavailable.also { logger.warn("{} lookup timed out", name) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LookupHttpException) {
            logger.warn("{} lookup failed with {}", name, e.message)
            unavailable
        } catch (e: Exception) {
            logger.warn("{} lookup failed ({})", name, e::class.simpleName)
            unavailable
        }
    }

    override fun close() {
        ownedClient?.close()
    }
}
