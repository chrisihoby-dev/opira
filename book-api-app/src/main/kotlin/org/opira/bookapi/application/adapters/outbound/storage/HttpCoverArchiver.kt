package org.opira.bookapi.application.adapters.outbound.storage

import arrow.core.NonEmptyList
import arrow.core.raise.catch
import arrow.core.raise.fold
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.ports.outbound.book.CoverSaveResult
import org.opira.book.domain.model.book.model.CoverRejection
import org.opira.book.domain.model.book.model.MAX_COVER_BYTES
import org.opira.book.domain.model.book.model.checkCover
import org.opira.common.security.isSafePublicUrl
import org.slf4j.LoggerFactory.getLogger
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Redirects followed for one cover; each one's target is checked like the link itself. */
private const val MAX_REDIRECTS = 3

/** Requests sent to one host at a time, whatever the number of books being integrated. */
const val DEFAULT_COVER_REQUESTS_PER_HOST = 2

private const val FIRST_REDIRECT_STATUS = 300
private const val LAST_REDIRECT_STATUS = 399
private val REDIRECT_STATUSES = FIRST_REDIRECT_STATUS..LAST_REDIRECT_STATUS

/** The answers by which a source asks to stop or to slow down: its host is then paused. */
private val PAUSING_STATUSES = setOf(
    HttpStatusCode.Forbidden,
    HttpStatusCode.TooManyRequests,
    HttpStatusCode.ServiceUnavailable,
)

/** How long a host is paused when it gives no `Retry-After` in seconds, and the longest pause it may ask for. */
private val DEFAULT_PAUSE = 15.minutes
private val LONGEST_PAUSE = 24.hours

/** What one request came to. */
private sealed interface Hop {
    class Image(val bytes: ByteArray) : Hop
    data class Redirect(val location: String) : Hop
    data object NotCopied : Hop
}

/**
 * Copies a cover from its source's link into the stack's storage ([saveCover]), politely and safely.
 *
 * - Every address, the link's and each redirect's (at most [MAX_REDIRECTS]), passes [isSafeUrl] before any request:
 *   no private, loopback, link-local or metadata address is ever reached (SSRF, guideline 06, section 4).
 * - At most [requestsPerHost] requests go to one host at a time, and the whole copy is bounded by [timeout].
 * - A host answering 403, 429 or 503 is paused for its `Retry-After` (in seconds, at most a day) or 15 minutes, and
 *   nothing is sent to it meanwhile. The pause lives in this instance: with several book API instances, each one
 *   learns it from its own first refusal, which is one request per instance.
 * - At most [MAX_COVER_BYTES] plus one byte is read; the bytes must be an accepted image ([checkCover]), whatever
 *   the source declares. Only then is the cover stored.
 * - It never raises for a failed copy: the answer is then null, and the book keeps the source's link.
 */
class HttpCoverArchiver(
    private val client: HttpClient,
    private val saveCover: CoverImageSaver,
    private val timeout: Duration,
    private val isSafeUrl: (String) -> Boolean = ::isSafePublicUrl,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val requestsPerHost: Int = DEFAULT_COVER_REQUESTS_PER_HOST,
) {
    private val logger = getLogger(HttpCoverArchiver::class.java)
    private val hostLimits = ConcurrentHashMap<String, Semaphore>()
    private val pausedUntil = ConcurrentHashMap<String, TimeMark>()

    /** The stored cover's path, or null when the cover at [link] was not copied. */
    suspend fun archive(link: String): String? {
        val host = hostOf(link) ?: return null
        if (isPaused(host)) return null
        return try {
            val hop = hostLimits.computeIfAbsent(host) { Semaphore(requestsPerHost) }.withPermit {
                withTimeoutOrNull(timeout) { download(link, MAX_REDIRECTS) }
            }
            when (hop) {
                is Hop.Image -> store(host, hop.bytes)
                null -> {
                    logger.info("No cover copied from {} within {}", host, timeout)
                    null
                }
                is Hop.Redirect, Hop.NotCopied -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            logger.warn("Could not copy a cover from {}: {}", host, e.javaClass.simpleName)
            null
        }
    }

    private suspend fun download(url: String, redirectsLeft: Int): Hop = when (val hop = request(url)) {
        is Hop.Redirect -> if (redirectsLeft > 0) {
            download(hop.location, redirectsLeft - 1)
        } else {
            logger.info("No cover copied from {}: more than {} redirects", hostOf(url), MAX_REDIRECTS)
            Hop.NotCopied
        }
        is Hop.Image, Hop.NotCopied -> hop
    }

    private suspend fun request(url: String): Hop {
        val host = hostOf(url) ?: return Hop.NotCopied
        if (!isSafeUrl(url)) {
            logger.warn("Refused to fetch a cover from {}: not a public address", host)
            return Hop.NotCopied
        }
        if (isPaused(host)) return Hop.NotCopied
        return client.prepareGet(url).execute { response -> answer(url, host, response) }
    }

    private suspend fun answer(url: String, host: String, response: HttpResponse): Hop {
        val status = response.status
        return when {
            status.isSuccess() -> readImage(host, response)
            status.value in REDIRECT_STATUSES ->
                response.headers[HttpHeaders.Location]
                    ?.let { Hop.Redirect(URLBuilder(url).takeFrom(it).buildString()) }
                    ?: Hop.NotCopied
            status in PAUSING_STATUSES -> {
                pause(host, status, response.headers[HttpHeaders.RetryAfter])
                Hop.NotCopied
            }
            else -> {
                logger.info("No cover copied from {}: it answered {}", host, status.value)
                Hop.NotCopied
            }
        }
    }

    private suspend fun readImage(host: String, response: HttpResponse): Hop {
        val declared = response.contentLength()
        if (declared != null && declared > MAX_COVER_BYTES) {
            logger.info("No cover copied from {}: {} bytes, over the limit", host, declared)
            return Hop.NotCopied
        }
        val bytes = response.bodyAsChannel().readBuffer(MAX_COVER_BYTES + 1L).readByteArray()
        return if (bytes.size > MAX_COVER_BYTES) {
            logger.info("No cover copied from {}: over the limit", host)
            Hop.NotCopied
        } else {
            Hop.Image(bytes)
        }
    }

    private suspend fun store(host: String, bytes: ByteArray): String? = fold(
        block = { checkCover(bytes) },
        recover = { reasons: NonEmptyList<CoverRejection> ->
            logger.info("No cover copied from {}: {}", host, reasons.joinToString())
            null
        },
        transform = { image ->
            when (val result = saveCover(image)) {
                is CoverSaveResult.Stored -> result.path
                is CoverSaveResult.Failed -> {
                    logger.warn("A cover from {} could not be stored: {}", host, result.message)
                    null
                }
            }
        },
    )

    /**
     * Whether the host of [link] is paused now: it answered 403, 429 or 503 and its pause has not run out. A bulk job
     * stops on it rather than walking on through covers that would not be asked for.
     */
    fun isPausedFor(link: String): Boolean = hostOf(link)?.let(::isPaused) ?: false

    private fun isPaused(host: String): Boolean {
        val until = pausedUntil[host] ?: return false
        if (until.hasPassedNow()) {
            pausedUntil.remove(host, until)
            return false
        }
        return true
    }

    private fun pause(host: String, status: HttpStatusCode, retryAfter: String?) {
        val wait = retryAfter?.trim()?.toLongOrNull()?.seconds?.coerceIn(Duration.ZERO, LONGEST_PAUSE) ?: DEFAULT_PAUSE
        pausedUntil[host] = timeSource.markNow() + wait
        logger.warn("{} answered {}: no cover is copied from it for {}", host, status.value, wait)
    }

    private fun hostOf(url: String): String? =
        catch({ Url(url).host.lowercase() }) { null }?.takeIf { it.isNotBlank() }
}

/**
 * The client covers are fetched with: no automatic redirect (the archiver checks each target first), no exception for
 * an error status, connect and socket timeouts of [timeout], and a `User-Agent` naming the application and, when
 * given, the operator's [contact] (Open Library asks for one).
 */
fun newCoverHttpClient(contact: String, timeout: Duration): HttpClient = HttpClient(CIO) {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = timeout.inWholeMilliseconds
        socketTimeoutMillis = timeout.inWholeMilliseconds
    }
    install(UserAgent) { agent = coverCopyUserAgent(contact) }
}

/** `Opira/1.0 (book cover copy; <contact>)`, the contact left out when blank and stripped of control characters. */
fun coverCopyUserAgent(contact: String): String {
    val cleanContact = contact.filterNot { it.isISOControl() }.trim()
    return if (cleanContact.isEmpty()) "Opira/1.0 (book cover copy)" else "Opira/1.0 (book cover copy; $cleanContact)"
}
