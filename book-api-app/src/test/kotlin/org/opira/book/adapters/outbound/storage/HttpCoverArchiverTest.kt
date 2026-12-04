package org.opira.book.adapters.outbound.storage

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainOnly
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.ktor.http.Url
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.ports.outbound.book.CoverSaveResult
import org.opira.book.domain.model.book.model.CoverImage
import org.opira.bookapi.application.adapters.outbound.storage.HttpCoverArchiver
import org.opira.bookapi.application.adapters.outbound.storage.coverCopyUserAgent
import org.opira.bookapi.application.adapters.outbound.storage.newCoverHttpClient
import org.opira.common.security.isSafePublicUrl
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

private const val STORED = "/storage/v1/object/public/images/books-cover/stored.png"
private const val CONTACT = "ops@example.org"

/** An in-memory storage: remembers the images it was given and answers [result]. */
private class RecordingSaver(private val result: CoverSaveResult = CoverSaveResult.Stored(STORED)) {
    private val lock = Mutex()
    val received = mutableListOf<CoverImage>()
    val port = CoverImageSaver { image ->
        lock.withLock { received += image }
        result
    }
}

/**
 * The real SSRF check, except for the test source's own address: the source runs on this machine's loopback, which
 * the check refuses. Any other loopback spelling (`localhost`) or private address is still refused by the real check.
 */
private fun allowingOnly(source: LocalCoverSource): (String) -> Boolean =
    { url -> Url(url).let { it.host == "127.0.0.1" && it.port == source.port() } || isSafePublicUrl(url) }

class HttpCoverArchiverTest : BehaviorSpec({
    val source = LocalCoverSource()
    beforeSpec { source.start() }
    afterSpec { source.stop() }

    fun newArchiver(
        saver: RecordingSaver,
        timeSource: TimeSource = TimeSource.Monotonic,
        timeout: Duration = 2.seconds,
    ) = HttpCoverArchiver(
        client = newCoverHttpClient(contact = CONTACT, timeout = timeout),
        saveCover = saver.port,
        timeout = timeout,
        isSafeUrl = allowingOnly(source),
        timeSource = timeSource,
    )

    Given("a source that serves an image") {
        val saver = RecordingSaver()

        When("its cover is copied") {
            val path = newArchiver(saver).archive(source.url("/png"))

            Then("the answer is the stored path, and the storage got the source's bytes") {
                path shouldBe STORED
                saver.received.map { it.bytes.toList() } shouldContainOnly listOf(LOCAL_PNG.toList())
            }
            Then("the request named the application and the operator's contact") {
                source.userAgents.last() shouldBe "Opira/1.0 (book cover copy; $CONTACT)"
            }
        }

        When("the link redirects to it on the same host") {
            val path = newArchiver(saver).archive(source.url("/to-png"))

            Then("the redirect is followed and the cover copied") {
                path shouldBe STORED
            }
        }

        When("the storage fails") {
            val path = newArchiver(RecordingSaver(CoverSaveResult.Failed("down"))).archive(source.url("/png"))

            Then("nothing is answered, so the book keeps its link") {
                path.shouldBeNull()
            }
        }
    }

    Given("links to addresses that are not public") {
        val saver = RecordingSaver()

        When("a link names this machine as localhost") {
            val path = newArchiver(saver).archive("http://localhost:${source.port()}/secret")

            Then("no request is sent and nothing is copied") {
                path.shouldBeNull()
                source.hitsOn("/secret") shouldBe 0
            }
        }

        When("a link names the cloud metadata address") {
            val path = newArchiver(saver).archive("http://169.254.169.254/latest/meta-data/")

            Then("nothing is copied") {
                path.shouldBeNull()
            }
        }

        When("a public link redirects to the metadata address or to localhost") {
            val toMetadata = newArchiver(saver).archive(source.url("/to-metadata"))
            val toLocalhost = newArchiver(saver).archive(source.url("/to-localhost"))

            Then("the redirect is not followed and nothing is copied") {
                toMetadata.shouldBeNull()
                toLocalhost.shouldBeNull()
                source.hitsOn("/secret") shouldBe 0
                saver.received.shouldBeEmpty()
            }
        }

        When("a link redirects to itself") {
            val before = source.hitsOn("/loop")
            val path = newArchiver(saver).archive(source.url("/loop"))

            Then("it gives up after the first request and three redirects") {
                path.shouldBeNull()
                source.hitsOn("/loop") - before shouldBe 4
            }
        }
    }

    Given("answers that are not a cover") {
        val saver = RecordingSaver()

        When("the source answers HTML, an SVG image, or 404") {
            val answers = listOf("/html", "/svg", "/missing").map { newArchiver(saver).archive(source.url(it)) }

            Then("nothing is copied or stored") {
                answers shouldBe listOf(null, null, null)
                saver.received.shouldBeEmpty()
            }
        }

        When("the image is one byte over the limit, announced or not") {
            val announced = newArchiver(saver).archive(source.url("/big"))
            val unannounced = newArchiver(saver).archive(source.url("/big-unannounced"))

            Then("nothing is stored") {
                announced.shouldBeNull()
                unannounced.shouldBeNull()
                saver.received.shouldBeEmpty()
            }
        }

        When("the source takes longer than the limit") {
            val start = System.nanoTime()
            val path = newArchiver(saver, timeout = 1.seconds).archive(source.url("/slow"))
            val elapsedMs = (System.nanoTime() - start) / 1_000_000

            Then("the copy gives up at the limit") {
                path.shouldBeNull()
                elapsedMs shouldBeLessThan 2_500L
            }
        }
    }

    Given("a source that asks to slow down") {
        val time = TestTimeSource()
        val saver = RecordingSaver()
        val archiver = newArchiver(saver, timeSource = time)

        When("it answers 429 with Retry-After: 120") {
            val pausedBefore = archiver.isPausedFor(source.url("/png"))
            archiver.archive(source.url("/busy")).shouldBeNull()
            val pausedAfter = archiver.isPausedFor(source.url("/png"))
            val busyHits = source.hitsOn("/busy")
            val pngHitsBefore = source.hitsOn("/png")
            val duringPause = archiver.archive(source.url("/png"))
            val pngHitsDuringPause = source.hitsOn("/png")
            time += 121.seconds
            val pausedLater = archiver.isPausedFor(source.url("/png"))
            val afterPause = archiver.archive(source.url("/png"))

            Then("nothing is sent to that host for 120 seconds, then copying resumes") {
                busyHits shouldBe 1
                duringPause.shouldBeNull()
                pngHitsDuringPause shouldBe pngHitsBefore
                afterPause shouldBe STORED
                source.hitsOn("/png") shouldBe pngHitsBefore + 1
            }

            Then("the pause can be asked about, for a bulk job to stop on it") {
                (Triple(pausedBefore, pausedAfter, pausedLater)) shouldBe Triple(false, true, false)
                archiver.isPausedFor("not a link") shouldBe false
            }
        }
    }

    Given("a source that is unavailable without saying for how long") {
        val time = TestTimeSource()
        val archiver = newArchiver(RecordingSaver(), timeSource = time)

        When("it answers 503") {
            archiver.archive(source.url("/unavailable")).shouldBeNull()
            time += 14.minutes
            val stillPaused = archiver.archive(source.url("/png"))
            time += 2.minutes
            val resumed = archiver.archive(source.url("/png"))

            Then("it is paused for 15 minutes") {
                stillPaused.shouldBeNull()
                resumed shouldBe STORED
            }
        }

        When("a source answers 404") {
            val fresh = newArchiver(RecordingSaver(), timeSource = time)
            fresh.archive(source.url("/missing")).shouldBeNull()
            val next = fresh.archive(source.url("/png"))

            Then("it is not paused: a missing cover is not a request to stop") {
                next shouldBe STORED
            }
        }
    }

    Given("many covers from one host at once") {
        val archiver = newArchiver(RecordingSaver())

        When("six are copied together") {
            val paths = coroutineScope {
                (1..6).map { async { archiver.archive(source.url("/counted?book=$it")) } }.awaitAll()
            }

            Then("all are copied, and no more than two requests were in flight at a time") {
                paths shouldBe List(6) { STORED }
                source.mostInFlight.get() shouldBe 2
            }
        }
    }

    Given("the contact put in the User-Agent") {
        When("it is blank, or carries a line break") {
            val blank = coverCopyUserAgent("  ")
            val injected = coverCopyUserAgent("ops@example.org\r\nX-Injected: 1")

            Then("a blank contact is left out, and control characters are removed") {
                blank shouldBe "Opira/1.0 (book cover copy)"
                injected shouldBe "Opira/1.0 (book cover copy; ops@example.orgX-Injected: 1)"
            }
        }
    }
})
