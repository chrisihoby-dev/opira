package org.opira.book.maintenance

import com.mongodb.client.model.Filters
import com.mongodb.client.model.Updates
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.util.Date
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.bson.types.ObjectId
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.usecase.collection.coverCopiesOf
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.maintenance.covers.COVER_LEASES
import org.opira.bookapi.maintenance.covers.COVER_LOG
import org.opira.bookapi.maintenance.covers.COVER_RUNS
import org.opira.bookapi.maintenance.covers.CoverBackfill
import org.opira.bookapi.maintenance.covers.CoverBackfillBooks
import org.opira.bookapi.maintenance.covers.CoverBackfillCommand
import org.opira.bookapi.maintenance.covers.CoverBackfillReport
import org.opira.bookapi.maintenance.covers.CoverBackfillSettings
import org.opira.bookapi.maintenance.covers.CoverBackfillStore
import org.opira.bookapi.maintenance.covers.CoverBackfillUndo
import org.opira.bookapi.maintenance.covers.CoverCopying
import org.opira.bookapi.maintenance.covers.CoverStopReason
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val OWNER = "test-host:1"
private const val OPEN_LIBRARY_LINK = "https://covers.openlibrary.org/b/id/1-L.jpg"

private fun gutenbergLink(number: Int) = "https://www.gutenberg.org/cache/epub/$number/pg$number.cover.medium.jpg"

/** The path of the copy of [link], in the stored-cover shape the domain accepts. */
private fun copyOf(link: String) =
    "/storage/v1/object/public/images/books-cover/${link.hashCode().toUInt().toString(16).padStart(64, '0')}.jpg"

private fun copy(source: CoverSource?, limit: Int = 100, apply: Boolean = false, resume: String? = null) =
    CoverBackfillCommand.Copy(database = "unused", source = source, limit = limit, apply = apply, resumeRunId = resume)

class CoverBackfillTest : BehaviorSpec() {

    init {
        val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(container))

        // Through the application's factory, so the migrations run (008 gives the log its unique index).
        val database = createMongoDatabase("mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}", "cover-backfill-db")
        val books = database.getCollection<Document>("books")
        val runs = database.getCollection<Document>(COVER_RUNS)
        val leases = database.getCollection<Document>(COVER_LEASES)
        val log = database.getCollection<Document>(COVER_LOG)

        /**
         * A source that copies every link except [failing], answers [known] copies as made before, and is paused once
         * [pauseAfter] copies were asked for. Every link it is asked to download is kept in [requested].
         */
        class Source(
            val failing: Set<String> = emptySet(),
            val known: Map<String, String> = emptyMap(),
            val pauseAfter: Int? = null,
            val whileCopying: suspend (String) -> Unit = {},
        ) {
            val requested = ConcurrentLinkedQueue<String>()
            val lookedUp = ConcurrentLinkedQueue<String>()
            private val archiver = CoverArchiver { link ->
                requested += link
                whileCopying(link)
                if (link in failing) null else copyOf(link)
            }
            private val finder = ArchivedCoverFinder { links ->
                lookedUp += links
                known.filterKeys { it in links }
            }

            fun copying(switchedOn: Set<CoverSource>) = CoverCopying(
                copiesOf = { links -> coverCopiesOf(archiveCover = archiver, findCopies = finder, links = links) },
                findCopies = { links -> finder(links) },
                isPausedFor = { pauseAfter != null && requested.size >= pauseAfter },
                switchedOn = switchedOn,
            )
        }

        fun job(source: Source, switchedOn: Set<CoverSource> = setOf(CoverSource.GUTENBERG), batchSize: Int = 2) =
            CoverBackfill(
                books = CoverBackfillBooks(database),
                store = CoverBackfillStore(database),
                copying = source.copying(switchedOn),
                owner = OWNER,
                settings = CoverBackfillSettings(batchSize = batchSize),
            )

        fun undo() = CoverBackfillUndo(CoverBackfillBooks(database), CoverBackfillStore(database), OWNER)

        suspend fun seed(cover: String, originalCover: String? = null): ObjectId {
            val id = ObjectId()
            books.insertOne(
                Document("_id", id).append("title", "Book $id").append("isbn", id.toHexString()).append("cover", cover)
                    .append("originalCover", originalCover),
            )
            return id
        }

        suspend fun coversOf(id: ObjectId): Pair<String?, String?> =
            books.find(Filters.eq("_id", id)).firstOrNull().shouldNotBeNull().let { it.getString("cover") to it.getString("originalCover") }

        suspend fun logStatuses(runId: String?): List<String> =
            log.find(Filters.eq("runId", runId)).toList().map { it.getString("status") }

        beforeTest {
            books.deleteMany(Document())
            runs.deleteMany(Document())
            leases.deleteMany(Document())
            log.deleteMany(Document())
        }

        Given("books of several sources, one Gutenberg cover copied before, and links that only look like Gutenberg's") {
            When("a dry run looks at Gutenberg, which is not even switched on") {
                Then("it counts what would be reused or downloaded, and downloads, writes and stores nothing") {
                    val copied = seed(gutenbergLink(1))
                    seed(gutenbergLink(2))
                    seed(gutenbergLink(3))
                    seed(OPEN_LIBRARY_LINK)
                    seed(copyOf("already a copy"), originalCover = gutenbergLink(4))
                    seed("https://notgutenberg.org/cover.jpg")
                    seed("https://www.gutenberg.org.evil.example/cover.jpg")
                    val source = Source(known = mapOf(gutenbergLink(1) to copyOf(gutenbergLink(1))))

                    val report = job(source, switchedOn = emptySet()).run(copy(CoverSource.GUTENBERG))

                    report.refusal.shouldBeNull()
                    report.linkedBooks shouldBe 3
                    report.counts shouldBe mapOf("examined" to 3L, "wouldReuse" to 1L, "wouldDownload" to 2L)
                    report.toText() shouldContain "nothing written, nothing downloaded"
                    source.requested.shouldBeEmpty()
                    coversOf(copied) shouldBe (gutenbergLink(1) to null)
                    runs.countDocuments() shouldBe 0
                    leases.countDocuments() shouldBe 0
                    log.countDocuments() shouldBe 0
                }
            }
        }

        Given("a source that is not switched on in COVER_COPY_SOURCES") {
            When("a run asks to apply") {
                Then("it is refused, naming the source's terms, and nothing is asked or written") {
                    val book = seed(OPEN_LIBRARY_LINK)
                    val source = Source()

                    val report = job(source).run(copy(CoverSource.OPEN_LIBRARY, apply = true))

                    report.refusal.shouldNotBeNull() shouldContain "open-library is not switched on in COVER_COPY_SOURCES"
                    report.refusal.shouldNotBeNull() shouldContain CoverSource.OPEN_LIBRARY.termsUrl
                    source.requested.shouldBeEmpty()
                    coversOf(book) shouldBe (OPEN_LIBRARY_LINK to null)
                    runs.countDocuments() shouldBe 0
                }
            }
        }

        Given("Gutenberg books: one copied before, one whose copy fails, one to copy; and an Open Library book") {
            When("a run applies to Gutenberg") {
                Then("the copies are written with the original link, the rest is left, and the run is logged and finished") {
                    val reused = seed(gutenbergLink(1))
                    val failing = seed(gutenbergLink(2))
                    val downloaded = seed(gutenbergLink(3))
                    val other = seed(OPEN_LIBRARY_LINK)
                    val source = Source(failing = setOf(gutenbergLink(2)), known = mapOf(gutenbergLink(1) to copyOf(gutenbergLink(1))))

                    val report = job(source).run(copy(CoverSource.GUTENBERG, apply = true))

                    coversOf(reused) shouldBe (copyOf(gutenbergLink(1)) to gutenbergLink(1))
                    coversOf(downloaded) shouldBe (copyOf(gutenbergLink(3)) to gutenbergLink(3))
                    coversOf(failing) shouldBe (gutenbergLink(2) to null)
                    coversOf(other) shouldBe (OPEN_LIBRARY_LINK to null)
                    source.requested.toList() shouldContainExactlyInAnyOrder listOf(gutenbergLink(2), gutenbergLink(3))
                    report.stopReason shouldBe CoverStopReason.QUEUE_EMPTY
                    report.counts shouldBe mapOf("examined" to 3L, "reused" to 1L, "downloaded" to 1L, "failed" to 1L, "written" to 2L)
                    runs.find(Filters.eq("_id", report.runId)).firstOrNull().shouldNotBeNull().getString("status") shouldBe "DONE"
                    leases.countDocuments() shouldBe 0
                    logStatuses(report.runId) shouldBe listOf("APPLIED", "APPLIED")
                }
            }

            When("an admin edits a cover while its copy is being made") {
                Then("the admin's cover stays, and the book is counted and logged as changed meanwhile") {
                    val edited = seed(gutenbergLink(1))
                    val source = Source(
                        whileCopying = { books.updateOne(Filters.eq("_id", edited), Updates.set("cover", "https://admin.example/c.jpg")) },
                    )

                    val report = job(source).run(copy(CoverSource.GUTENBERG, apply = true))

                    coversOf(edited) shouldBe ("https://admin.example/c.jpg" to null)
                    report.counts["changedMeanwhile"] shouldBe 1L
                    report.counts["written"].shouldBeNull()
                    logStatuses(report.runId) shouldBe listOf("SKIPPED")
                }
            }
        }

        Given("five Gutenberg books") {
            When("a run stops at its limit, then is resumed") {
                Then("it continues after the last book it handled, and finishes with the counts of both invocations") {
                    val ids = (1..5).map { seed(gutenbergLink(it)) }

                    val first = job(Source()).run(copy(CoverSource.GUTENBERG, limit = 3, apply = true))
                    val afterFirst = ids.map { coversOf(it).second }
                    val second = job(Source()).run(copy(null, apply = true, resume = first.runId))

                    first.stopReason shouldBe CoverStopReason.LIMIT
                    first.toText() shouldContain "--resume=${first.runId} --apply"
                    afterFirst shouldBe listOf(gutenbergLink(1), gutenbergLink(2), gutenbergLink(3), null, null)
                    second.runId shouldBe first.runId
                    second.stopReason shouldBe CoverStopReason.QUEUE_EMPTY
                    second.counts["examined"] shouldBe 5L
                    second.counts["written"] shouldBe 5L
                    ids.map { coversOf(it).first } shouldBe (1..5).map { copyOf(gutenbergLink(it)) }
                }
            }

            When("the source asks to stop after the first batch") {
                Then("the run stops there, and can be resumed") {
                    (1..5).forEach { seed(gutenbergLink(it)) }

                    val report = job(Source(pauseAfter = 1)).run(copy(CoverSource.GUTENBERG, apply = true))

                    report.stopReason shouldBe CoverStopReason.SOURCE_PAUSED
                    report.counts["examined"] shouldBe 2L
                    runs.find(Filters.eq("_id", report.runId)).firstOrNull().shouldNotBeNull().getString("status") shouldBe "STOPPED"
                }
            }

            When("every copy fails, two batches in a row") {
                Then("the run stops instead of walking through the whole source, and writes nothing") {
                    val ids = (1..5).map { seed(gutenbergLink(it)) }

                    val report = job(Source(failing = (1..5).map(::gutenbergLink).toSet())).run(copy(CoverSource.GUTENBERG, apply = true))

                    report.stopReason shouldBe CoverStopReason.COPIES_FAILING
                    report.counts["examined"] shouldBe 4L
                    ids.map { coversOf(it).first } shouldBe (1..5).map(::gutenbergLink)
                }
            }

            When("another run holds the lease") {
                Then("the run is refused, and nothing is asked") {
                    seed(gutenbergLink(1))
                    leases.insertOne(
                        Document("_id", "cover-backfill").append("runId", "other").append("owner", "elsewhere")
                            .append("expiresAt", Date(System.currentTimeMillis() + 5.minutes.inWholeMilliseconds)),
                    )
                    val source = Source()

                    val report = job(source).run(copy(CoverSource.GUTENBERG, apply = true))

                    report.refusal.shouldNotBeNull() shouldContain "Another run holds the lease"
                    source.requested.shouldBeEmpty()
                }
            }
        }

        Given("a run that copied three covers, one of a book that already kept an original link") {
            When("an admin then edits one of the books, and the run is undone") {
                Then("the others get their link and their original back, the edited one is left, and the run cannot be undone again or resumed") {
                    val plain = seed(gutenbergLink(1))
                    val withOriginal = seed(gutenbergLink(2), originalCover = "https://www.gutenberg.org/old.jpg")
                    val edited = seed(gutenbergLink(3))
                    val run = job(Source()).run(copy(CoverSource.GUTENBERG, apply = true))
                    books.updateOne(Filters.eq("_id", edited), Updates.set("cover", "https://admin.example/c.jpg"))

                    val report = undo().undo(run.runId.shouldNotBeNull())

                    report.counts shouldBe mapOf("putBack" to 2L, "changedSince" to 1L)
                    report.toText() shouldContain "Undo of cover copy run ${run.runId} (gutenberg): covers put back"
                    coversOf(plain) shouldBe (gutenbergLink(1) to null)
                    coversOf(withOriginal) shouldBe (gutenbergLink(2) to "https://www.gutenberg.org/old.jpg")
                    coversOf(edited) shouldBe ("https://admin.example/c.jpg" to gutenbergLink(3))
                    runs.find(Filters.eq("_id", run.runId)).firstOrNull().shouldNotBeNull().getString("status") shouldBe "UNDONE"
                    leases.countDocuments() shouldBe 0
                    undo().undo(run.runId).refusal shouldBe "This run was already undone."
                    job(Source()).run(copy(null, apply = true, resume = run.runId)).refusal shouldBe
                        "This run was undone; start a new one."
                }
            }

            When("an unknown run is undone or resumed") {
                Then("both are refused") {
                    undo().undo("no-such-run").refusal shouldBe "There is no run with this id."
                    job(Source()).run(copy(null, apply = true, resume = "no-such-run")) shouldBe
                        CoverBackfillReport(dryRun = false, source = null, runId = "no-such-run", refusal = "There is no run with this id.")
                }
            }
        }
    }
}
