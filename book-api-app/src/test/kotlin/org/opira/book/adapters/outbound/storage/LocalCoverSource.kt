package org.opira.book.adapters.outbound.storage

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.delay
import org.opira.book.domain.model.book.model.MAX_COVER_BYTES
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A small PNG-signed image, which the domain's checks accept as a cover. */
val LOCAL_PNG: ByteArray = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyOf(64)

/**
 * A cover source on this machine's loopback (`127.0.0.1`, a random port), with one path per behaviour a real source
 * may show. It counts the requests each path received, and how many were in flight at once.
 */
class LocalCoverSource {
    private val hits = ConcurrentHashMap<String, AtomicInteger>()
    private val inFlight = AtomicInteger()
    val mostInFlight = AtomicInteger()
    val userAgents: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration> =
        embeddedServer(Netty, port = 0, host = "127.0.0.1") {
            intercept(ApplicationCallPipeline.Plugins) {
                hits.computeIfAbsent(context.request.path()) { AtomicInteger() }.incrementAndGet()
                context.request.header(HttpHeaders.UserAgent)?.let { userAgent -> userAgents += userAgent }
            }
            routing {
                get("/png") { call.respondBytes(LOCAL_PNG, ContentType.Image.PNG) }
                get("/secret") { call.respondBytes(LOCAL_PNG, ContentType.Image.PNG) }
                get("/html") { call.respondText("<html><body>not a cover</body></html>", ContentType.Text.Html) }
                get("/svg") { call.respondText("<svg xmlns=\"http://www.w3.org/2000/svg\"/>", ContentType.Image.SVG) }
                get("/big") { call.respondBytes(LOCAL_PNG.copyOf(MAX_COVER_BYTES + 1), ContentType.Image.PNG) }
                get("/big-unannounced") {
                    call.respondBytesWriter(ContentType.Image.PNG) { writeFully(LOCAL_PNG.copyOf(MAX_COVER_BYTES + 1)) }
                }
                get("/missing") { call.respondText("no such cover", status = HttpStatusCode.NotFound) }
                get("/busy") {
                    call.response.header(HttpHeaders.RetryAfter, "120")
                    call.respondText("slow down", status = HttpStatusCode.TooManyRequests)
                }
                get("/unavailable") { call.respondText("down", status = HttpStatusCode.ServiceUnavailable) }
                get("/to-png") { call.respondRedirect("/png") }
                get("/to-metadata") { call.respondRedirect("http://169.254.169.254/latest/meta-data/") }
                get("/to-localhost") { call.respondRedirect("http://localhost:${port()}/secret") }
                get("/loop") { call.respondRedirect("/loop") }
                get("/slow") {
                    delay(SLOW_ANSWER)
                    call.respondBytes(LOCAL_PNG, ContentType.Image.PNG)
                }
                get("/counted") {
                    val now = inFlight.incrementAndGet()
                    mostInFlight.accumulateAndGet(now, ::maxOf)
                    try {
                        delay(COUNTED_ANSWER)
                        call.respondBytes(LOCAL_PNG, ContentType.Image.PNG)
                    } finally {
                        inFlight.decrementAndGet()
                    }
                }
            }
        }

    private var boundPort = 0

    fun port(): Int = boundPort

    /** `http://127.0.0.1:<port><path>`. */
    fun url(path: String): String = "http://127.0.0.1:$boundPort$path"

    fun hitsOn(path: String): Int = hits[path]?.get() ?: 0

    suspend fun start() {
        server.start(wait = false)
        boundPort = server.engine.resolvedConnectors().first().port
    }

    fun stop() = server.stop(gracePeriodMillis = 0, timeoutMillis = STOP_TIMEOUT_MS)

    private companion object {
        val SLOW_ANSWER = 3.seconds
        val COUNTED_ANSWER = 300.milliseconds
        const val STOP_TIMEOUT_MS = 1_000L
    }
}
