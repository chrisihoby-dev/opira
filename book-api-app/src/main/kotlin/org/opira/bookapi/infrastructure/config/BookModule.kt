package org.opira.bookapi.infrastructure.config

import arrow.core.curried
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.storage.storage
import io.ktor.server.plugins.di.DependencyRegistry
import io.ktor.server.plugins.di.resolve
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.opira.book.application.ports.inbound.book.BookRegistrationUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.inbound.book.SaveUploadedCoverUseCase
import org.opira.book.application.ports.inbound.collection.CollectedBooksIntegrationUseCase
import org.opira.book.application.ports.inbound.errorFixer.BookErrorFixUseCase
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.BookFacetsFetcher
import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookMerger
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheReader
import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheWriter
import org.opira.book.application.ports.outbound.errorFixer.FixQuotaGate
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.usecase.errorFixer.proposeBookFix
import org.opira.book.application.usecase.errorFixer.proposeBookFixWithinLimits
import org.opira.book.application.usecase.collection.integrateCollectedBooks
import org.opira.book.application.usecase.book.registerBook
import org.opira.book.application.usecase.book.saveAndValidateBooks
import org.opira.book.application.usecase.book.saveUploadedCover
import org.opira.book.application.usecase.book.validateBooks
import org.opira.bookapi.application.adapters.inbound.book.service.BookCoverService
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.collection.service.IntegrationProcessService
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.BookErrorFixService
import org.opira.bookapi.application.adapters.outbound.errorFixer.AiFixerSettings
import org.opira.bookapi.application.adapters.outbound.errorFixer.buildBookFiller
import org.opira.bookapi.application.adapters.outbound.lookup.LookupSettings
import org.opira.bookapi.application.adapters.outbound.lookup.buildBookMetadataLookup
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFacets
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFailureRepository
import org.opira.bookapi.application.adapters.outbound.persistence.FixQuotaLimits
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCatalogSeedMarker
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoFixProposalCache
import org.opira.bookapi.application.adapters.outbound.persistence.MongoFixQuotaGate
import org.opira.bookapi.application.adapters.outbound.persistence.MongoResolvedRecordsPurger
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCoverCopyFinder
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource.API
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource.SCRAP
import org.opira.bookapi.application.adapters.outbound.storage.HttpCoverArchiver
import org.opira.bookapi.application.adapters.outbound.storage.SupabaseCoverImageSaver
import org.opira.bookapi.application.adapters.outbound.storage.newCoverHttpClient

internal const val QUALIFIER_VALIDATE_AND_SAVE_BOOK = "validateAndSaveBook"
private const val QUALIFIER_SCRAP = "scrap"
private const val QUALIFIER_API = "api"

fun DependencyRegistry.bookModule(config: AppConfig, closeWhenStopped: (AutoCloseable) -> Unit) {
    // Book repositories
    provide { MongoCollectedBookRepository(resolve()) }
    provide { MongoValidatedBookRepository(resolve()) }
    provide { MongoCatalogSeedMarker(resolve()) }
    provide { MongoBookFacets(resolve()) }
    provide { MongoBookFailureRepository(resolve()) }
    provide { MongoResolvedRecordsPurger(resolve()) }
    provide<MissingFieldsFiller> {
        buildBookFiller(
            AiFixerSettings(
                apiKey = config.openRouterApiKey,
                model = config.openRouterModel,
                timeout = config.openRouterTimeoutSeconds.seconds,
            )
        )
    }
    // The fixer owns one HTTP client for the whole application: release it when the application stops.
    cleanup<MissingFieldsFiller> { (it as? AutoCloseable)?.close() }

    // Catalog lookups (our own books by ISBN, Open Library, Google Books) share one HTTP client: release it on shutdown.
    provide<BookMetadataLookup> {
        buildBookMetadataLookup(
            settings = LookupSettings(
                googleBooksUrl = config.googleBooksUrl,
                googleBooksApiKey = config.googleBooksApiKey,
                openLibraryUrl = config.openLibraryUrl,
                timeout = config.lookupTimeoutSeconds.seconds,
            ),
            findBookByIsbn = resolve<MongoValidatedBookRepository>()::findBookById,
        )
    }
    cleanup<BookMetadataLookup> { (it as? AutoCloseable)?.close() }

    // Books integrators
    provide<BooksValidationUseCase> {
        BooksValidationUseCase { bookInfos, authorsRequired ->
            validateBooks(bookInfos, authorsRequired)
        }
    }

    provide<BooksValidationStorageUseCase>(QUALIFIER_VALIDATE_AND_SAVE_BOOK) {
        val mongoValidatedBookRepository = resolve<MongoValidatedBookRepository>()
        val bookEntitiesSaver = BookEntitiesSaver(mongoValidatedBookRepository::saveBooks)
        val purgeResolvedRecords = ResolvedRecordsPurger(resolve<MongoResolvedRecordsPurger>()::purge)
        val validBookIsbns = ValidBookIsbnLookup(mongoValidatedBookRepository::findStoredIsbns)
        val validateBooks = resolve<BooksValidationUseCase>()

        BooksValidationStorageUseCase { bookInfos, authorsRequired, bookErrorsSaver ->
            saveAndValidateBooks(
                validateBooks = validateBooks,
                bookEntitiesSaver = bookEntitiesSaver,
                purgeResolvedRecords = purgeResolvedRecords,
                validBookIsbns = validBookIsbns,
                bookInfos = bookInfos,
                authorsRequired = authorsRequired,
                bookErrorsSaver = bookErrorsSaver
            )
        }
    }


    // Book services
    provide {
        val mongoCollectedBookRepository = resolve<MongoCollectedBookRepository>()
        val mongoValidatedBookRepository = resolve<MongoValidatedBookRepository>()

        val erroneousBookDetailsFetcher =
            ErroneousBookDetailsFetcher(mongoCollectedBookRepository::getErroneousBookById)

        BookSearchService(
            booksPaginatedSearcher = BooksPaginatedSearcher(mongoValidatedBookRepository::findBooksBySearchTerm),
            erroneousBooksPaginatedSearcher = BooksPaginatedSearcher(mongoCollectedBookRepository::findErroneousBooks),
            bookDetailsFetcher = BookDetailsFetcher(mongoValidatedBookRepository::findBookById),
            erroneousBookDetailsFetcher = erroneousBookDetailsFetcher,
            bookFacetsFetcher = BookFacetsFetcher(resolve<MongoBookFacets>()::fetchFacets),
        )
    }

    provide<CollectedBooksIntegrationUseCase>(QUALIFIER_SCRAP) {
        val mongoCollectedBookRepository = resolve<MongoCollectedBookRepository>()
        val mongoBookFailureRepository = resolve<MongoBookFailureRepository>()
        val collectedBookMerger = CollectedBookMerger(mongoCollectedBookRepository::saveCollectedBooks)

        val booksValidatorSaver = resolve<BooksValidationStorageUseCase>(QUALIFIER_VALIDATE_AND_SAVE_BOOK)
        val bookErrorsSaver = BookErrorsSaver(mongoBookFailureRepository::saveBookErrors.curried()(SCRAP))
        val coverArchiver = CoverArchiver(resolve<HttpCoverArchiver>()::archive)
        val coverCopyFinder = resolve<ArchivedCoverFinder>()

        CollectedBooksIntegrationUseCase { books, authorsRequired ->
            integrateCollectedBooks(
                collectedBookMerger = collectedBookMerger,
                booksValidatorSaver = booksValidatorSaver,
                bookErrorsSaver = bookErrorsSaver,
                archiveCover = coverArchiver,
                findCoverCopies = coverCopyFinder,
                books = books,
                copiedCoverSources = config.coverCopySources,
                authorsRequired = authorsRequired
            )
        }
    }

    provide<CollectedBooksIntegrationUseCase>(QUALIFIER_API) {
        val mongoCollectedBookRepository = resolve<MongoCollectedBookRepository>()
        val mongoBookFailureRepository = resolve<MongoBookFailureRepository>()
        val collectedBookMerger = CollectedBookMerger(
            mongoCollectedBookRepository::saveCollectedBooks
        )
        val booksValidatorSaver = resolve<BooksValidationStorageUseCase>(QUALIFIER_VALIDATE_AND_SAVE_BOOK)
        val bookErrorsSaver = BookErrorsSaver(mongoBookFailureRepository::saveBookErrors.curried()(API))
        val coverArchiver = CoverArchiver(resolve<HttpCoverArchiver>()::archive)
        val coverCopyFinder = resolve<ArchivedCoverFinder>()

        CollectedBooksIntegrationUseCase { books, authorsRequired ->
            integrateCollectedBooks(
                collectedBookMerger = collectedBookMerger,
                booksValidatorSaver = booksValidatorSaver,
                bookErrorsSaver = bookErrorsSaver,
                archiveCover = coverArchiver,
                findCoverCopies = coverCopyFinder,
                books = books,
                copiedCoverSources = config.coverCopySources,
                authorsRequired = authorsRequired
            )
        }
    }

    // Operating limits: counters and cached proposals live in MongoDB, so they hold across all pods.
    provide<FixQuotaGate> {
        MongoFixQuotaGate(
            database = resolve(),
            limits = FixQuotaLimits(perAdminPerMinute = config.fixRateLimitPerMinute, globalPerDay = config.fixDailyCap),
        )
    }
    provide { MongoFixProposalCache(database = resolve(), ttl = config.fixCacheTtlMinutes.minutes) }
    provide<FixProposalCacheReader> { resolve<MongoFixProposalCache>() }
    provide<FixProposalCacheWriter> { resolve<MongoFixProposalCache>() }

    provide<BookErrorFixUseCase> {
        val filler = resolve<MissingFieldsFiller>()
        val lookup = resolve<BookMetadataLookup>()
        val gate = resolve<FixQuotaGate>()
        val cacheReader = resolve<FixProposalCacheReader>()
        val cacheWriter = resolve<FixProposalCacheWriter>()
        BookErrorFixUseCase { adminId, bookToFix ->
            proposeBookFixWithinLimits(
                adminId = adminId,
                book = bookToFix,
                propose = { stored -> proposeBookFix(book = stored, lookup = lookup, fill = filler) },
                gate = gate,
                cached = cacheReader,
                remember = cacheWriter,
            )
        }
    }

    provide {
        IntegrationProcessService(
            scrapUseCase = resolve(QUALIFIER_SCRAP),
            apiUseCase = resolve(QUALIFIER_API)
        )
    }
    provide {
        val mongoCollectedBookRepository = resolve<MongoCollectedBookRepository>()
        BookErrorFixService(
            bookErrorFixUseCase = resolve(),
            erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher(mongoCollectedBookRepository::getErroneousBookById)
        )
    }
    provide<BookRegistrationUseCase> {
        val bookEntitiesSaver = BookEntitiesSaver(resolve<MongoValidatedBookRepository>()::saveBooks)
        val purgeResolvedRecords = ResolvedRecordsPurger(resolve<MongoResolvedRecordsPurger>()::purge)
        val validateBooks = resolve<BooksValidationUseCase>()

        BookRegistrationUseCase { bookInfo ->
            registerBook(
                validateBooks = validateBooks,
                bookEntitiesSaver = bookEntitiesSaver,
                purgeResolvedRecords = purgeResolvedRecords,
                bookInfo = bookInfo,
            )
        }
    }
    provide {
        val mongoCollectedBookRepository = resolve<MongoCollectedBookRepository>()
        BooksRegistrationService(
            bookRegistrationUseCase = resolve(),
            erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher(mongoCollectedBookRepository::getErroneousBookById),
        )
    }

    // Uploaded covers: stored in the stack's Supabase Storage with the book API's service-role client.
    provide { SupabaseCoverImageSaver(resolve<SupabaseClient>().storage.from(config.storageBucket), config.coverFolder) }
    // A copy already made is found on a valid book or on a collected record (one that became valid leaves the
    // collected records), so both are asked.
    provide<ArchivedCoverFinder> { ArchivedCoverFinder(MongoCoverCopyFinder(resolve())::find) }
    // One archiver for both integrations, so its per-host limits and pauses hold for every collected book.
    provide {
        val timeout = config.coverCopyTimeoutSeconds.seconds
        HttpCoverArchiver(
            client = newCoverHttpClient(contact = config.coverCopyContact, timeout = timeout).also(closeWhenStopped),
            saveCover = CoverImageSaver(resolve<SupabaseCoverImageSaver>()::save),
            timeout = timeout,
        )
    }
    provide<SaveUploadedCoverUseCase> {
        val coverSaver = CoverImageSaver(resolve<SupabaseCoverImageSaver>()::save)
        SaveUploadedCoverUseCase { bytes -> saveUploadedCover(saveCoverImage = coverSaver, bytes = bytes) }
    }
    provide { BookCoverService(saveUploadedCover = resolve(), copiedSources = config.coverCopySources) }
}
