package org.opira.book.maintenance

import com.mongodb.client.model.Filters
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.nio.file.Files
import java.nio.file.Path
import java.util.Date
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.bson.types.ObjectId
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.validationMessage
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.maintenance.enrichment.EnrichmentFilter
import org.opira.bookapi.maintenance.enrichment.EnrichmentOptions
import org.opira.bookapi.maintenance.enrichment.EnrichmentSettings
import org.opira.bookapi.maintenance.enrichment.EnrichmentStage
import org.opira.bookapi.maintenance.enrichment.EnrichmentStore
import org.opira.bookapi.maintenance.enrichment.RateLimitBreaker
import org.opira.bookapi.maintenance.enrichment.StopReason
import org.opira.bookapi.maintenance.enrichment.aiStage
import org.opira.bookapi.maintenance.enrichment.assembleEnrichment
import org.opira.bookapi.maintenance.enrichment.catalogStage
import org.opira.bookapi.maintenance.enrichment.assembleUndo
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val ISBN_COMPLETE = "9780306406157"
private const val ISBN_PARTIAL = "9780134757599"
private const val ISBN_UNKNOWN = "9781861972712"
private const val ISBN_THIRD = "9780262033848"
private const val COVER_URL = "https://covers.example/found.png"
private const val FOUND_DESCRIPTION = "A description found in the catalog."
private const val OWNER = "test-owner"
private const val SAMPLE_SEED = 7
private const val FAST_BACKOFF_MS = 1L
private const val SOME_MINUTES = 5
private const val TWO = 2L
private const val THREE = 3L
private const val THIRTY = 30L
private const val AI_MODEL = "acme/test-model"
private const val RATE_LIMITED_CODE = 429
private const val SAMPLING = 3

/** A fixed failure id for record [n]: sampling hashes the id, so random ids would make the sampled count random. */
private fun fixedFailureId(n: Long) = ObjectId("%024x".format(n))

private val BOTH = arrayOf(MissingField.COVER, MissingField.DESCRIPTION)

class BulkEnrichmentTest : BehaviorSpec() {

    init {
        val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(27017)
        install(TestContainerProjectExtension(container))

        val database = createMongoDatabase("mongodb://${container.host}:${container.getMappedPort(27017)}", "enrichment-test-db")
        val collected = database.getCollection<Document>("collected-books")
        val failures = database.getCollection<Document>("book-failures")
        val books = database.getCollection<Document>("books")
        val runs = database.getCollection<Document>("enrichment-runs")
        val leases = database.getCollection<Document>("enrichment-leases")
        val log = database.getCollection<Document>("enrichment-log")
        val sampleDirectory = Files.createTempDirectory("enrichment-sample")
        afterSpec { sampleDirectory.toFile().deleteRecursively() }

        val catalog = mapOf(
            ISBN_COMPLETE to BookCandidate(EvidenceSource.CATALOG, "cat-1", isbn = ISBN_COMPLETE, description = FOUND_DESCRIPTION, cover = COVER_URL),
            ISBN_PARTIAL to BookCandidate(EvidenceSource.CATALOG, "cat-2", isbn = ISBN_PARTIAL, description = FOUND_DESCRIPTION),
            ISBN_THIRD to BookCandidate(EvidenceSource.CATALOG, "cat-3", isbn = ISBN_THIRD, description = FOUND_DESCRIPTION, cover = COVER_URL),
        )
        val lookup = BookMetadataLookup { query -> LookupResult(listOfNotNull(query.isbn?.let(catalog::get))) }
        val fastSettings = EnrichmentSettings(batchSize = 2, rateLimitBackoff = FAST_BACKOFF_MS.milliseconds)

        fun job(withLookup: BookMetadataLookup = lookup, breaker: RateLimitBreaker = RateLimitBreaker()) =
            assembleEnrichment(database, catalogStage(withLookup, breaker), sampleDirectory, OWNER, fastSettings, Random(SAMPLE_SEED))

        fun aiJob(filler: MissingFieldsFiller, breaker: RateLimitBreaker = RateLimitBreaker()) =
            assembleEnrichment(database, aiStage(filler, breaker, AI_MODEL), sampleDirectory, OWNER, fastSettings, Random(SAMPLE_SEED))

        suspend fun seed(
            bookId: String,
            isbn: String?,
            vararg missing: MissingField,
            failureId: ObjectId? = null,
            source: String = "API",
        ) {
            collected.insertOne(
                Document("source", source).append(
                    "brut",
                    Document("bookId", bookId).append("title", "Title $bookId").append("price", "").append("cover", "")
                        .append("category", "").append("detailUrl", "").append("description", null).append("isbn", isbn)
                        .append("authors", listOf("An Author")).append("createdAt", Date()).append("updatedAt", Date()),
                ),
            )
            failures.insertOne(
                Document("bookId", bookId).append("source", source).append("createdAt", Date())
                    .append("errors", missing.map { Document("type", "VALIDATION").append("message", it.validationMessage) })
                    .apply { failureId?.let { append("_id", it) } },
            )
        }

        /** A record whose description is the only gap: everything else is there. */
        suspend fun seedDescriptionOnly(bookId: String, title: String) {
            collected.insertOne(
                Document("source", "API").append(
                    "brut",
                    Document("bookId", bookId).append("title", title).append("price", "").append("cover", COVER_URL)
                        .append("category", "").append("detailUrl", "").append("description", null).append("isbn", ISBN_UNKNOWN)
                        .append("authors", listOf("An Author")).append("createdAt", Date()).append("updatedAt", Date()),
                ),
            )
            failures.insertOne(
                Document("bookId", bookId).append("source", "API").append("createdAt", Date())
                    .append("errors", listOf(Document("type", "VALIDATION").append("message", MissingField.DESCRIPTION.validationMessage))),
            )
        }

        suspend fun failureMessages(bookId: String): List<String>? =
            failures.find(Filters.eq("bookId", bookId)).toList().firstOrNull()
                ?.getList("errors", Document::class.java)?.map { it.getString("message") }

        suspend fun rawRecord(bookId: String): Document? = collected.find(Filters.eq("brut.bookId", bookId)).toList().firstOrNull()
        suspend fun bookIsbns() = books.find().toList().map { it.getString("isbn") }.sorted()

        // Not beforeEach: that runs before each leaf, i.e. after the When block that seeded the data.
        beforeContainer {
            listOf(collected, failures, books, runs, leases, log).forEach { collection -> collection.deleteMany(Filters.empty()) }
        }

        Given("three failing records: a catalog completes one, fills part of another, and knows nothing of the third") {
            suspend fun seedThree() {
                seed("rec-complete", ISBN_COMPLETE, *BOTH)
                seed("rec-partial", ISBN_PARTIAL, *BOTH)
                seed("rec-unknown", ISBN_UNKNOWN, *BOTH)
                seed("rec-no-isbn", null, MissingField.ISBN, MissingField.DESCRIPTION)
            }
            val options = EnrichmentOptions(
                filter = EnrichmentFilter(missing = setOf(MissingField.DESCRIPTION), present = setOf(MissingField.ISBN)),
            )

            When("a dry run is made") {
                seedThree()
                val report = job().run(options)

                Then("it reports what would happen, from the queue the triage screens show") {
                    report.dryRun shouldBe true
                    report.stopReason shouldBe StopReason.QUEUE_EMPTY
                    report.counts["processed"] shouldBe THREE
                    report.counts["complete"] shouldBe 1L
                    report.counts["partial"] shouldBe 1L
                    report.counts["untouched.NO_MATCH"] shouldBe 1L
                }

                Then("nothing is written: records, failure rows, books, runs and the log are as they were") {
                    failures.countDocuments() shouldBe 4L
                    collected.countDocuments() shouldBe 4L
                    books.countDocuments() shouldBe 0L
                    runs.countDocuments() shouldBe 0L
                    log.countDocuments() shouldBe 0L
                    leases.countDocuments() shouldBe 0L
                }

                Then("a review file holds the two proposals") {
                    val path = report.samplePath.shouldNotBeNull()
                    Files.readString(Path.of(path)) shouldContain FOUND_DESCRIPTION
                }
            }

            When("the job is applied") {
                seedThree()
                val report = job().run(options.copy(apply = true))

                Then("the completed record is a valid book and its raw record and failure row are gone") {
                    bookIsbns() shouldContainExactly listOf(ISBN_COMPLETE)
                    rawRecord("rec-complete").shouldBeNull()
                    failureMessages("rec-complete").shouldBeNull()
                    report.counts["savedAsValid"] shouldBe 1L
                }

                Then("the partly filled record keeps what was found, and its failure row lists only what is still missing") {
                    rawRecord("rec-partial").shouldNotBeNull().get("brut", Document::class.java)
                        .getString("description") shouldBe FOUND_DESCRIPTION
                    failureMessages("rec-partial") shouldContainExactly listOf(MissingField.COVER.validationMessage)
                    report.counts["stillInvalid"] shouldBe 1L
                }

                Then("the record the catalog knows nothing about, and the one outside the filter, are untouched") {
                    failureMessages("rec-unknown") shouldContainExactly BOTH.map { it.validationMessage }
                    failureMessages("rec-no-isbn") shouldContainExactly
                        listOf(MissingField.ISBN, MissingField.DESCRIPTION).map { it.validationMessage }
                }

                Then("the run is stored as done, each change is logged with its source, and the lease is released") {
                    val run = runs.find().toList().single()
                    run.getString("status") shouldBe "DONE"
                    log.countDocuments() shouldBe TWO
                    log.find(Filters.eq("bookId", "rec-complete")).toList().single().getString("status") shouldBe "APPLIED"
                    leases.countDocuments() shouldBe 0L
                }
            }

            When("an applied run is undone") {
                seedThree()
                val before = rawRecord("rec-partial").shouldNotBeNull()
                val report = job().run(options.copy(apply = true))
                val undo = assembleUndo(database, OWNER).undo(report.runId.shouldNotBeNull())

                Then("the valid book is removed and the records and failure rows are back as they were") {
                    undo.restored shouldBe TWO
                    undo.booksRemoved shouldBe 1L
                    books.countDocuments() shouldBe 0L
                    rawRecord("rec-complete").shouldNotBeNull()
                    failureMessages("rec-complete") shouldContainExactly BOTH.map { it.validationMessage }
                    rawRecord("rec-partial") shouldBe before
                    failureMessages("rec-partial") shouldContainExactly BOTH.map { it.validationMessage }
                }

                Then("the run is marked undone, and undoing again changes nothing") {
                    runs.find().toList().single().getString("status") shouldBe "UNDONE"
                    assembleUndo(database, OWNER).undo(report.runId.shouldNotBeNull()).restored shouldBe 0L
                }
            }
        }

        Given("a scraped book that a catalog can fill only in part") {
            When("the job is applied") {
                seed("rec-scraped", ISBN_PARTIAL, *BOTH, source = "SCRAP")
                job().run(EnrichmentOptions(apply = true))

                Then("it keeps its one failure row, still marked as scraped, listing only what is still missing") {
                    failures.find().toList().map { it.getString("bookId") to it.getString("source") } shouldContainExactly
                        listOf("rec-scraped" to "SCRAP")
                    failureMessages("rec-scraped") shouldContainExactly listOf(MissingField.COVER.validationMessage)
                }
            }
        }

        Given("a valid book that already exists with the ISBN a run completes") {
            When("the run is applied and then undone") {
                seed("rec-complete", ISBN_COMPLETE, *BOTH)
                books.insertOne(Document("isbn", ISBN_COMPLETE).append("title", "Existing").append("createdAt", Date(0)))
                val report = job().run(EnrichmentOptions(apply = true))
                assembleUndo(database, OWNER).undo(report.runId.shouldNotBeNull())

                Then("the existing book is not removed by the undo") {
                    bookIsbns() shouldContainExactly listOf(ISBN_COMPLETE)
                }
            }
        }

        Given("three records a catalog can complete") {
            suspend fun seedCompletable() {
                seed("rec-1", ISBN_COMPLETE, *BOTH)
                seed("rec-2", ISBN_PARTIAL, *BOTH)
                seed("rec-3", ISBN_THIRD, *BOTH)
            }

            When("a run stops at its limit and is resumed") {
                seedCompletable()
                val first = job().run(EnrichmentOptions(apply = true, limit = 1))
                val runId = first.runId.shouldNotBeNull()
                val storedAfterFirst = runs.find().toList().single()
                val second = job().run(EnrichmentOptions(apply = true, resumeRunId = runId))

                Then("the first invocation stops at the limit with its position stored") {
                    first.stopReason shouldBe StopReason.LIMIT
                    first.counts["processed"] shouldBe 1L
                    storedAfterFirst.getString("status") shouldBe "STOPPED"
                    storedAfterFirst.getString("cursor").shouldNotBeNull()
                }

                Then("the resumed invocation finishes the queue without looking at a record twice") {
                    second.stopReason shouldBe StopReason.QUEUE_EMPTY
                    second.runId shouldBe runId
                    second.counts["processed"] shouldBe THREE
                    log.countDocuments() shouldBe THREE
                    runs.countDocuments() shouldBe 1L
                    books.countDocuments() shouldBe 2L
                }
            }

            When("the budget allows two lookups") {
                seedCompletable()
                val report = job().run(EnrichmentOptions(apply = true, budget = 2))

                Then("it stops cleanly after two records") {
                    report.stopReason shouldBe StopReason.BUDGET
                    report.counts["processed"] shouldBe TWO
                    report.counts["lookedUp"] shouldBe TWO
                }
            }

            When("a catalog keeps answering too many requests") {
                seedCompletable()
                val breaker = RateLimitBreaker()
                val limited = BookMetadataLookup {
                    breaker.trip("Test catalog")
                    LookupResult(warnings = listOf("Test catalog is unavailable; this proposal does not use it."))
                }
                val report = job(limited, breaker).run(EnrichmentOptions(apply = true))

                Then("it waits once, asks again, then stops without counting the record, and a later run can resume") {
                    report.stopReason shouldBe StopReason.RATE_LIMITED
                    report.counts["processed"] shouldBe null
                    failures.countDocuments() shouldBe THREE
                    val resumed = job().run(EnrichmentOptions(apply = true, resumeRunId = report.runId))
                    resumed.stopReason shouldBe StopReason.QUEUE_EMPTY
                    resumed.counts["processed"] shouldBe THREE
                }
            }
        }

        Given("records for the opt-in AI stage: a book the model knows, one it does not, one it guesses at, one that lacks more") {
            val good = "A history of how a small river town grew into a regional power over two centuries, told through its merchants."
            val answers = mapOf("Known Work" to good, "Guessed Work" to "$good It is probably from 1987.")
            var modelCalls = 0
            val filler = MissingFieldsFiller { book, _ ->
                modelCalls++
                FillerResponse.Suggestion(description = answers[book.title])
            }
            suspend fun seedAi() {
                modelCalls = 0
                seedDescriptionOnly("ai-known", "Known Work")
                seedDescriptionOnly("ai-unknown", "Obscure Work")
                seedDescriptionOnly("ai-guess", "Guessed Work")
                seed("ai-two-gaps", ISBN_UNKNOWN, *BOTH)
            }
            val aiOptions = EnrichmentOptions(stage = EnrichmentStage.AI, filter = EnrichmentFilter(missing = setOf(MissingField.DESCRIPTION)))

            When("a dry run of the AI stage is made") {
                seedAi()
                val report = aiJob(filler).run(aiOptions)

                Then("the model is asked only about the three records whose description is the only gap") {
                    modelCalls shouldBe 3
                    report.counts["processed"] shouldBe 4L
                    report.counts["lookedUp"] shouldBe THREE
                    report.counts["untouched.NOT_DESCRIPTION_ONLY"] shouldBe 1L
                }

                Then("one text is accepted, one is a null answer, and the guess is refused with the rules that refused it") {
                    report.counts["complete"] shouldBe 1L
                    report.counts["untouched.AI_NO_ANSWER"] shouldBe 1L
                    report.counts["untouched.AI_REJECTED"] shouldBe 1L
                    report.counts["rejected.HEDGED"] shouldBe 1L
                    report.counts["rejected.UNEXPLAINED_NUMBER"] shouldBe 1L
                    report.toText() shouldContain "Stage: ai (model $AI_MODEL)"
                }

                Then("nothing is written, and the review file names the model and holds only the accepted text") {
                    failures.countDocuments() shouldBe 4L
                    books.countDocuments() shouldBe 0L
                    runs.countDocuments() shouldBe 0L
                    leases.countDocuments() shouldBe 0L
                    val review = Files.readString(Path.of(report.samplePath.shouldNotBeNull()))
                    review shouldContain good
                    review shouldContain "AI ($AI_MODEL)"
                    review shouldNotContain "probably"
                }
            }

            When("the AI stage is applied") {
                seedAi()
                val report = aiJob(filler).run(aiOptions.copy(apply = true))

                Then("the accepted text becomes a valid book whose description is marked as written by the model") {
                    report.refusal shouldBe null
                    report.counts["savedAsValid"] shouldBe 1L
                    val saved = books.find().toList().single()
                    saved.getString("description") shouldBe good
                    saved.get("fieldOrigins", Document::class.java).getString("description") shouldBe "AI"
                    saved.get("fieldSources", Document::class.java).getString("description") shouldBe "AI ($AI_MODEL)"
                }

                Then("its raw record and failure row are gone, and the three records left alone are untouched") {
                    rawRecord("ai-known").shouldBeNull()
                    failureMessages("ai-known").shouldBeNull()
                    failures.countDocuments() shouldBe THREE
                    failureMessages("ai-unknown") shouldContainExactly listOf(MissingField.DESCRIPTION.validationMessage)
                }

                Then("the run is logged as an AI run, and undoing it removes the book and restores the record") {
                    runs.find().toList().single().getString("stage") shouldBe "ai"
                    val undo = assembleUndo(database, OWNER).undo(report.runId.shouldNotBeNull())
                    undo.booksRemoved shouldBe 1L
                    books.countDocuments() shouldBe 0L
                    rawRecord("ai-known").shouldNotBeNull()
                }
            }

            When("a stopped AI run is resumed without naming the stage") {
                seedAi()
                val first = aiJob(filler).run(aiOptions.copy(apply = true, limit = 1))
                val wrong = job().run(EnrichmentOptions(apply = true, resumeRunId = first.runId))
                val right = aiJob(filler).run(aiOptions.copy(apply = true, resumeRunId = first.runId))

                Then("the catalog stage refuses to continue it, and the AI stage continues it") {
                    wrong.refusal.shouldNotBeNull() shouldContain "started with the ai stage"
                    right.refusal shouldBe null
                    right.stopReason shouldBe StopReason.QUEUE_EMPTY
                }
            }

            When("the model answers too many requests") {
                seedAi()
                val breaker = RateLimitBreaker()
                val limited = MissingFieldsFiller { _, _ -> FillerResponse.Failure(RATE_LIMITED_CODE, "rate limited") }
                val report = aiJob(limited, breaker).run(aiOptions)

                Then("the job waits once, asks again, then stops without counting that record") {
                    report.stopReason shouldBe StopReason.RATE_LIMITED
                    report.counts["processed"] shouldBe 1L
                }
            }
        }

        Given("thirty failing records and a run that takes one in three") {
            val sampled = EnrichmentFilter(every = SAMPLING)

            When("it is run, stopped at its limit and resumed") {
                // Fixed ids: with the driver's random ones, fewer than 3 records were sampled about once in 1,900 runs.
                (1..THIRTY).forEach { seed("rec-$it", ISBN_UNKNOWN, *BOTH, failureId = fixedFailureId(it)) }
                val ids = failures.find().toList().map { it.getObjectId("_id").toHexString() }
                val expected = ids.count(sampled::takes).toLong()
                val first = job().run(EnrichmentOptions(filter = sampled, apply = true, limit = 2))
                val second = job().run(EnrichmentOptions(apply = true, resumeRunId = first.runId))

                Then("only the sampled records are looked at, and the others are counted as skipped") {
                    (expected in 3 until THIRTY) shouldBe true
                    second.counts["processed"] shouldBe expected
                    second.counts["notSampled"] shouldBe THIRTY - expected
                }

                Then("the sampling is stored with the run, so the resumed run keeps it") {
                    second.stopReason shouldBe StopReason.QUEUE_EMPTY
                    runs.find().toList().single().get("filter", Document::class.java).getInteger("every") shouldBe SAMPLING
                }
            }
        }

        Given("a failure row whose record is gone") {
            When("the job is applied") {
                failures.insertOne(
                    Document("bookId", "ghost").append("source", "API")
                        .append("errors", listOf(Document("type", "VALIDATION").append("message", MissingField.DESCRIPTION.validationMessage))),
                )
                seed("rec-1", ISBN_COMPLETE, *BOTH)
                val report = job().run(EnrichmentOptions(apply = true))

                Then("the queue still reaches the other records") {
                    report.stopReason shouldBe StopReason.QUEUE_EMPTY
                    books.countDocuments() shouldBe 1L
                }
            }
        }

        Given("another run that holds the lease") {
            When("a second run is applied") {
                seed("rec-1", ISBN_COMPLETE, *BOTH)
                val holder = EnrichmentStore(database)
                holder.tryAcquireLease("other-run", OWNER, SOME_MINUTES.minutes) shouldBe true
                val report = job().run(EnrichmentOptions(apply = true))

                Then("it is refused and changes nothing") {
                    report.refusal.shouldNotBeNull() shouldContain "lease"
                    books.countDocuments() shouldBe 0L
                    runs.countDocuments() shouldBe 0L
                    failureMessages("rec-1") shouldContainExactly BOTH.map { it.validationMessage }
                }
            }
        }

        Given("the lease") {
            When("it is held, renewed, expired and released") {
                var now = 0L
                val store = EnrichmentStore(database) { now }
                val ttl = SOME_MINUTES.minutes

                Then("only one run holds it at a time, and an expired lease can be taken over") {
                    store.tryAcquireLease("run-a", OWNER, ttl) shouldBe true
                    store.tryAcquireLease("run-b", OWNER, ttl) shouldBe false
                    store.tryAcquireLease("run-a", OWNER, ttl) shouldBe true
                    store.renewLease("run-b", ttl) shouldBe false
                    now += ttl.inWholeMilliseconds + 1
                    store.tryAcquireLease("run-b", OWNER, ttl) shouldBe true
                    store.renewLease("run-a", ttl) shouldBe false
                    store.releaseLease("run-a")
                    store.tryAcquireLease("run-a", OWNER, ttl) shouldBe false
                    store.releaseLease("run-b")
                    store.tryAcquireLease("run-a", OWNER, ttl) shouldBe true
                }
            }
        }
    }
}
