package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.scraping.pauseStatefulScraping
import org.opira.book.application.usecase.collection.scraping.resumeStatefulScraping
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PROCESSING

private const val ITEM_MS = 500L
private const val BATCH = 10
private const val OTHER_WORKER = "another worker"
private const val OTHER_ITEM = "item of the other worker"

private val SILENT = object : ScrapingObserverPorts, ApiObserverPorts {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

/** One lease, with the ownership rules of the Postgres table. A test sets [owner] to play another worker, or an expiry. */
private class OneLease : LeasePorts {
    var owner: String? = null
    var onceTaken: suspend () -> Unit = {}

    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean {
        if (owner != null && owner != workerId) return false
        owner = workerId
        onceTaken()
        return true
    }

    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = owner == workerId

    override suspend fun releaseLease(sessionId: String, workerId: String) {
        delay(1) // a database call: it does nothing in a coroutine that is already cancelled
        if (owner == workerId) owner = null
    }
}

/** The shared fake, with a database that fails on demand. */
private class FlakyRepository : FakeCollectionSessionRepository() {
    var failNextRead = false
    var failNextRevert = false

    override suspend fun getSession(sessionId: String): CollectionSession? {
        if (failNextRead) {
            failNextRead = false
            error("the database did not answer")
        }
        return super.getSession(sessionId)
    }

    override suspend fun revertProcessingItems(sessionId: String): Int {
        if (failNextRevert) {
            failNextRevert = false
            error("the database did not answer")
        }
        return super.revertProcessingItems(sessionId)
    }
}

/** A paused session of [items] items, each taking [itemMs] to collect, one at a time, on one database and one lease. */
private abstract class PausedSession(private val itemMs: Long) {
    val repo = FlakyRepository()
    val lease = OneLease()
    val collected = mutableListOf<String>()
    val stored = mutableListOf<String>()
    var mostAtOnce = 0
    private var atOnce = 0
    protected lateinit var id: String

    protected val store = CollectedBookStorer { books: List<CollectedBookInfos> ->
        stored += books.filterIsInstance<CollectedBook>().map { it.bookInfo.id }
        StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = books.size, bookProcessSuccessCount = books.size))
    }

    abstract suspend fun create(): PausedSession
    abstract suspend fun resume(concurrency: Int? = null, delayMs: Long? = null)

    suspend fun pause() = pauseStatefulScraping(id, sessions = repo, pauser = repo, pausedObserver = SILENT)

    protected suspend fun collect(item: String) {
        atOnce++
        mostAtOnce = maxOf(mostAtOnce, atOnce)
        try {
            delay(itemMs)
        } finally {
            atOnce--
        }
        collected += item
    }

    /** Another worker takes the session over, with one item in its hands. */
    suspend fun takenOver() {
        lease.owner = OTHER_WORKER
        repo.insertQueuedItems(listOf(itemOfOtherWorker()))
    }

    protected abstract fun itemOfOtherWorker(): CollectionQueueItem

    fun session() = repo.sessions.getValue(id)

    /** How many items at once, and the pause before each, as stored. */
    fun pace(): Pair<Int, Long> = when (val session = session()) {
        is CollectionSession.WebScrape -> session.concurrency to session.delayMs
        is CollectionSession.ApiCollection -> session.concurrency to session.delayMs
    }

    fun statusOf(item: String) = repo.queuedItems.getValue(item).status
}

private class PausedScraping(private val items: Int, itemMs: Long = ITEM_MS) : PausedSession(itemMs) {
    private val ports = ScrapingEnginePorts(repo, lease, SILENT)
    private val convertUrls = ScopedUrlToScrapedItemConverter { scrape ->
        scrape { route ->
            collect(route.url)
            CollectedBook(BookInfo.ScrapedBookInfo(id = route.url, title = "t"))
        }
    }

    override suspend fun create(): PausedScraping {
        id = repo.createSession(
            CollectionTarget.WebScrape.SearchSession(
                initiatedBy = "admin", searchQuery = "q", dataSource = DataSource.BOOKS_TO_SCRAPE, concurrency = 1, delayMs = 0L,
            ),
        ).id
        repo.markHarvestingComplete(id, null)
        repo.updateSessionStatus(id, PAUSED)
        repo.insertQueuedItems((1..items).map { url("$it", PENDING) })
        return this
    }

    private fun url(name: String, status: QueuedItemStatus) = ScrapeUrl(name, id, name, null, status, null)

    override fun itemOfOtherWorker() = url(OTHER_ITEM, PROCESSING)

    override suspend fun resume(concurrency: Int?, delayMs: Long?) =
        resumeStatefulScraping(
            id,
            concurrency = concurrency,
            delayMs = delayMs,
            ports = ports,
            harvestCatalog = NOTHING_TO_HARVEST,
            convertUrls = convertUrls,
            storeBooks = store,
            recordRuntime = RUNTIME_NOT_RECORDED,
        )
}

private class PausedApi(items: Int, itemMs: Long = ITEM_MS) : PausedSession(itemMs) {
    private val ports = ApiEnginePorts(repo, lease, SILENT)
    private val fetchPage = ApiBooksPageFetcher { query ->
        val name = "${query.pageIndex + 1}"
        collect(name)
        val book = BookInfo.ApiBookInfo(
            id = name, isbn = "", title = "t", cover = "", category = "", detailUrl = "", description = "",
        )
        ApiFetchResult.Success(listOf(CollectedBook(book)), isLastPage = query.pageIndex >= items - 1)
    }

    override suspend fun create(): PausedApi {
        id = repo.createSession(
            CollectionTarget.ApiCollection.SimpleIndexedQuery(
                initiatedBy = "admin", query = "q", dataSource = DataSource.GUTENBERG, concurrency = 1, delayMs = 0L,
            ),
        ).id
        repo.updateSessionStatus(id, PAUSED)
        repo.insertQueuedItems(listOf(ApiPage("${id}_page_0", id, 0, PENDING, null)))
        return this
    }

    override fun itemOfOtherWorker() = ApiPage(OTHER_ITEM, id, 0, PROCESSING, null)

    override suspend fun resume(concurrency: Int?, delayMs: Long?) =
        resumeStatefulApiIntegration(
            id,
            concurrency = concurrency,
            delayMs = delayMs,
            ports = ports,
            fetchPage = fetchPage,
            storeBooks = store,
            recordRuntime = RUNTIME_NOT_RECORDED,
        )
}

class SessionHandoverTest : BehaviorSpec({

    val engines = listOf<Pair<String, (items: Int, itemMs: Long) -> PausedSession>>(
        "scraping" to { items, itemMs -> PausedScraping(items, itemMs) },
        "API" to { items, itemMs -> PausedApi(items, itemMs) },
    )

    engines.forEach { (engine, newSession) ->

        Given("a running $engine session of 30 items") {
            When("it is paused, and resumed 100 ms later") {
                val run = newSession(3 * BATCH, ITEM_MS).create()
                runTest {
                    launch { run.resume() }
                    delay(1_250)
                    run.pause()
                    delay(100)
                    launch { run.resume() }
                }

                Then("one worker at a time runs it") {
                    run.mostAtOnce shouldBe 1
                }

                Then("it completes, with every item stored and counted once") {
                    run.session().status shouldBe COMPLETED
                    run.stored.sorted() shouldBe (1..3 * BATCH).map { "$it" }.sorted()
                    run.session().totalScraped shouldBe 3 * BATCH
                }

                Then("at most the batch in flight at the pause is read again") {
                    run.collected.size shouldBeLessThanOrEqual 4 * BATCH
                }
            }

            When("it is paused in the middle of a batch") {
                val run = newSession(3 * BATCH, 20 * ITEM_MS).create()
                var ownerAfterOneSecond: String? = "not read"
                runTest {
                    launch { run.resume() }
                    delay(1_250)
                    run.pause()
                    delay(1_000)
                    ownerAfterOneSecond = run.lease.owner
                }

                Then("its worker stops and gives the lease back within a second, not at the end of the batch") {
                    ownerAfterOneSecond shouldBe null
                    run.collected.shouldBeEmpty()
                }
            }

            When("the application shuts down in the middle of a batch") {
                val run = newSession(3 * BATCH, ITEM_MS).create()
                runTest {
                    val worker = launch { run.resume() }
                    delay(1_250)
                    worker.cancelAndJoin()
                }

                Then("its lease is given back, so the next worker does not wait for the expiry") {
                    run.lease.owner shouldBe null
                }
            }

            When("it is resumed twice at once, then paused") {
                val run = newSession(3 * BATCH, ITEM_MS).create()
                runTest {
                    launch { run.resume() }
                    launch { run.resume() }
                    delay(3_250)
                    run.pause()
                }

                Then("one worker ran it, and the second resume does not start it again after the pause") {
                    run.mostAtOnce shouldBe 1
                    run.session().status shouldBe PAUSED
                }
            }
        }

        Given("a paused $engine session whose lease is still held") {
            When("its worker died, and the lease expires 20 seconds after the resume") {
                val run = newSession(2, ITEM_MS).create()
                run.lease.owner = OTHER_WORKER
                var collectedBeforeExpiry = -1
                runTest {
                    launch { run.resume() }
                    delay(20_000)
                    collectedBeforeExpiry = run.collected.size
                    run.lease.owner = null
                }

                Then("the resume waits for the expiry, then runs the session") {
                    collectedBeforeExpiry shouldBe 0
                    run.session().status shouldBe COMPLETED
                }
            }

            When("the lease is never given back") {
                val run = newSession(2, ITEM_MS).create()
                run.lease.owner = OTHER_WORKER
                runTest { run.resume() }

                Then("the session stays paused, untouched, and says why it was not resumed") {
                    run.session().status shouldBe PAUSED
                    run.session().pauseReason.orEmpty() shouldContain "was not resumed"
                    run.collected.shouldBeEmpty()
                    run.lease.owner shouldBe OTHER_WORKER
                }
            }
        }

        Given("a $engine session of 30 items, one at a time, whose resume asks for another pace") {
            When("the session is paused and free") {
                val run = newSession(3 * BATCH, ITEM_MS).create()
                // The API engine queues one page after each page it has read: three at once need three in the queue.
                if (engine == "API") {
                    run.repo.insertQueuedItems((1..2).map { ApiPage("page $it", run.session().id, it, PENDING, null) })
                }
                runTest { run.resume(concurrency = 3) }

                Then("its worker takes the new pace at once, and what was not asked for stays") {
                    run.mostAtOnce shouldBe 3
                    run.pace() shouldBe (3 to 0L)
                    run.session().status shouldBe COMPLETED
                }
            }

            When("another worker already runs it") {
                val run = newSession(3 * BATCH, ITEM_MS).create()
                run.lease.owner = OTHER_WORKER
                run.repo.updateSessionStatus(run.session().id, IN_PROGRESS)
                runTest { run.resume(concurrency = 3, delayMs = 700L) }

                Then("the pace of that worker does not change") { run.pace() shouldBe (1 to 0L) }
            }

            When("it stops being paused just after its worker took the lease") {
                val run = newSession(3 * BATCH, ITEM_MS).create()
                run.lease.onceTaken = { run.repo.updateSessionStatus(run.session().id, COMPLETED) }
                runTest { run.resume(concurrency = 3, delayMs = 700L) }

                Then("nothing is written: this resume did not take it up") {
                    run.session().status shouldBe COMPLETED
                    run.pace() shouldBe (1 to 0L)
                }
            }

            When("its previous worker never gives the lease back") {
                val run = newSession(3 * BATCH, ITEM_MS).create()
                run.lease.owner = OTHER_WORKER
                runTest { run.resume(concurrency = 3, delayMs = 700L) }

                Then("the session stays paused, at its own pace") {
                    run.session().status shouldBe PAUSED
                    run.pace() shouldBe (1 to 0L)
                }
            }
        }

        Given("a $engine worker that lost its session to another worker, which has an item in flight") {
            When("it notices at the end of its last batch") {
                // One batch: ten URLs for the scraping engine, one page for the API engine.
                val run = newSession(if (engine == "API") 1 else BATCH, ITEM_MS).create()
                runTest {
                    launch { run.resume() }
                    delay(ITEM_MS / 2)
                    run.takenOver()
                }

                Then("it does not complete the session, and leaves the other worker's item and lease alone") {
                    run.session().status shouldBe IN_PROGRESS
                    run.statusOf(OTHER_ITEM) shouldBe PROCESSING
                    run.lease.owner shouldBe OTHER_WORKER
                }
            }

            When("it notices in the middle of a batch") {
                val run = newSession(BATCH, 50 * ITEM_MS).create()
                runTest {
                    launch { run.resume() }
                    delay(1_250)
                    run.takenOver()
                }

                Then("it stops without returning the other worker's item to the queue") {
                    run.stored.shouldBeEmpty()
                    run.session().status shouldBe IN_PROGRESS
                    run.statusOf(OTHER_ITEM) shouldBe PROCESSING
                }
            }
        }

        Given("a $engine session and a database that fails once") {
            When("it fails while the session is being resumed") {
                val run = newSession(2, ITEM_MS).create()
                run.repo.failNextRevert = true
                runTest { run.resume() }
                val afterError = run.session()
                val ownerAfterError = run.lease.owner
                runTest { run.resume() }

                Then("the session is paused with the error, and its lease is free") {
                    afterError.status shouldBe PAUSED
                    afterError.pauseReason.orEmpty() shouldContain "the database did not answer"
                    ownerAfterError shouldBe null
                }

                Then("the next resume runs it") {
                    run.session().status shouldBe COMPLETED
                    run.session().pauseReason shouldBe null
                }
            }

            When("it fails while the worker checks for a pause") {
                val run = newSession(2, 5 * ITEM_MS).create()
                runTest {
                    launch { run.resume() }
                    delay(250)
                    run.repo.failNextRead = true
                }

                Then("the session goes on: the next check decides") {
                    run.repo.failNextRead shouldBe false
                    run.session().status shouldBe COMPLETED
                    run.collected shouldBe listOf("1", "2")
                }
            }
        }
    }
})
