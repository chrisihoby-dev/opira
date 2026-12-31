package org.opira.bookapi.maintenance.enrichment

import arrow.core.curried
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import java.nio.file.Path
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import org.opira.book.application.ports.inbound.book.BookRegistrationUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.application.usecase.book.saveAndValidateBooks
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.application.usecase.errorFixer.decideAiDescription
import org.opira.book.application.usecase.errorFixer.decideEnrichment
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.EnrichmentDecision
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.outbound.lookup.CatalogIsbnLookup
import org.opira.bookapi.application.adapters.outbound.lookup.CompositeBookMetadataLookup
import org.opira.bookapi.application.adapters.outbound.lookup.OpenLibraryLookup
import org.opira.bookapi.application.adapters.outbound.lookup.newLookupHttpClient
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFailureRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoResolvedRecordsPurger
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource.API

/** Open Library allows one request per second without a named contact: stay just under it. */
private val OPEN_LIBRARY_INTERVAL: Duration = 1100.milliseconds

/**
 * The lookup the job asks: only the [sources] it was given. Open Library is paced (one request per interval, counted
 * only when a request is really made) and watched for "too many requests"; the owned HTTP client is released when the returned lookup is closed. Google Books is not offered here
 * (its API terms limit storing its content).
 */
internal fun buildEnrichmentLookup(
    sources: Set<EnrichmentSource>,
    openLibraryUrl: String,
    timeout: Duration,
    findBookByIsbn: suspend (String) -> BookItem?,
    breaker: RateLimitBreaker,
): CompositeBookMetadataLookup {
    val client = newLookupHttpClient()
    val entries = sources.sortedBy { it.ordinal }.map { source ->
        when (source) {
            EnrichmentSource.CATALOG -> EvidenceSource.CATALOG.label to CatalogIsbnLookup(findBookByIsbn)
            EnrichmentSource.OPEN_LIBRARY ->
                EvidenceSource.OPEN_LIBRARY.label to RequestPacer(OPEN_LIBRARY_INTERVAL).let { pacer ->
                    OpenLibraryLookup(client, openLibraryUrl, beforeRequest = pacer::await)
                        .watchedBy(EvidenceSource.OPEN_LIBRARY.label, breaker)
                }
        }
    }
    return CompositeBookMetadataLookup(entries, timeout, client)
}

/** The catalog stage: [lookup] decides, and a "too many requests" answer seen by [breaker] makes the job back off. */
internal fun catalogStage(lookup: BookMetadataLookup, breaker: RateLimitBreaker) = StageAccess(
    stage = EnrichmentStage.CATALOG,
    decide = { book -> decideEnrichment(lookup = lookup, book = book) },
    breaker = breaker,
)

/**
 * The opt-in AI stage: [filler] writes the description of a record whose description is its only gap. A 429 from the
 * model backs the job off like a catalog does. A text that passes is flagged as written by [modelId], so the review
 * file and the log say which model wrote it.
 */
internal fun aiStage(filler: MissingFieldsFiller, breaker: RateLimitBreaker, modelId: String): StageAccess {
    val watched = filler.watchedBy("AI ($modelId)", breaker)
    return StageAccess(
        stage = EnrichmentStage.AI,
        decide = { book -> decideAiDescription(fill = watched, book = book).writtenBy("AI ($modelId)") },
        breaker = breaker,
        model = modelId,
    )
}

private fun EnrichmentDecision.writtenBy(source: String): EnrichmentDecision = when (this) {
    is EnrichmentDecision.Complete -> copy(filled = filled.mapValues { (_, provenance) -> provenance.copy(source = source) })
    is EnrichmentDecision.Partial, is EnrichmentDecision.Untouched -> this
}

/**
 * Connects the job to the database. The registration is wired like the application wires it (`BookModule`): the same
 * validation, the same save, the same purge of resolved records. A change to that wiring belongs in both places. Only a
 * refusal differs: the admin's form then stores nothing, while the job has already changed the record ([recordRegistration]).
 */
internal fun assembleEnrichment(
    database: MongoDatabase,
    stage: StageAccess,
    sampleDirectory: Path,
    owner: String,
    settings: EnrichmentSettings = EnrichmentSettings(),
    random: Random = Random.Default,
): BulkEnrichment {
    val collected = MongoCollectedBookRepository(database)
    val validated = MongoValidatedBookRepository(database)
    val store = EnrichmentStore(database)
    val registration = BooksRegistrationService(
        bookRegistrationUseCase = recordRegistration(database, validated),
        erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher(collected::getErroneousBookById),
    )
    val applier = EnrichmentApplier(EnrichmentRecords(database), registration, validated::findStoredIsbns, store)
    return BulkEnrichment(
        queue = { filter, after, size ->
            collected.findEnrichmentBatch(filter.missing, filter.present, filter.source.toFilter(), after, size)
        },
        stageAccess = stage,
        store = store,
        applier = applier,
        environment = EnrichmentEnvironment(sampleDirectory, owner, random),
        settings = settings,
    )
}

internal fun assembleUndo(database: MongoDatabase, owner: String, settings: EnrichmentSettings = EnrichmentSettings()) =
    EnrichmentUndo(EnrichmentStore(database), EnrichmentRecords(database), settings.leaseTtl, owner)

/**
 * How the job registers a record. A record that is still invalid gets its errors stored, because the values the job accepted
 * are already on the record; one whose ISBN is already on a valid book is purged.
 */
private fun recordRegistration(database: MongoDatabase, validated: MongoValidatedBookRepository): BookRegistrationUseCase {
    val bookEntitiesSaver = BookEntitiesSaver(validated::saveBooks)
    val purgeResolvedRecords = ResolvedRecordsPurger(MongoResolvedRecordsPurger(database)::purge)
    val validBookIsbns = ValidBookIsbnLookup(validated::findStoredIsbns)
    val validate = BooksValidationUseCase { bookInfos, authorsRequired -> validateBooks(bookInfos, authorsRequired) }
    val bookErrorsSaver = BookErrorsSaver(MongoBookFailureRepository(database)::saveBookErrors.curried()(API))
    return BookRegistrationUseCase { bookInfo ->
        saveAndValidateBooks(
            validateBooks = validate,
            bookEntitiesSaver = bookEntitiesSaver,
            purgeResolvedRecords = purgeResolvedRecords,
            validBookIsbns = validBookIsbns,
            bookInfos = listOf(bookInfo),
            authorsRequired = true,
            bookErrorsSaver = bookErrorsSaver,
        )
    }
}
