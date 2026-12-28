package org.opira.book.application.usecase.collection

import arrow.core.toNonEmptyListOrNone
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.inbound.collection.IntegrationOutcome
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookMerger
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.usecase.utils.buildProcessReportModel
import org.opira.book.domain.model.book.model.AccessRefusedError
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.EncounteredExternalError
import org.opira.book.domain.model.book.model.PageParsingError
import org.opira.book.domain.model.book.model.SourceUnavailableError
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError as ScrapingAccessRefusedError

/**
 * Integrates collected books: copies the covers of the sources in [copiedCoverSources] into the stack's storage
 * ([archiveCovers], reusing a copy already made), saves the collected records and validates and saves the books, both with
 * the copied covers, then records the pages that failed. That comes last: a batch answered as [IntegrationOutcome.NotSaved]
 * is collected again, and its failed pages must not be recorded twice.
 */
context(
    collectedBookMerger: CollectedBookMerger,
    booksValidatorSaver: BooksValidationStorageUseCase,
    bookErrorsSaver: BookErrorsSaver,
    archiveCover: CoverArchiver,
    findCoverCopies: ArchivedCoverFinder
)
suspend fun integrateCollectedBooks(
    books: List<CollectedBookInfos>,
    copiedCoverSources: Set<CoverSource>,
    authorsRequired: Boolean = true
): IntegrationOutcome {
    val collectedBookInfos = books.filterIsInstance<CollectedBook>().map(::collectedBookToBookInfo)
    val bookInfos = archiveCovers(collectedBookInfos, copiedCoverSources)
    val successfulBooks = bookInfos.map(::CollectedBook)
    val failedBooks = books.mapNotNull {
        when (it) {
            is CollectionProcessError -> SourceUnavailableError(it.error)
            is BookPageError -> PageParsingError(it.error, it.pageUrl)
            is ScrapingAccessRefusedError -> AccessRefusedError(it.error, url = it.pageUrl)
            else -> null
        }
    }

    collectedBookMerger(successfulBooks)

    val validationReport = booksValidatorSaver(
        bookInfos = bookInfos,
        authorsRequired = authorsRequired,
        bookErrorsSaver = bookErrorsSaver
    )

    if (validationReport.saveFailed()) return IntegrationOutcome.NotSaved

    failedBooks.toNonEmptyListOrNone().onSome { nonEmptyFailedBooks ->
        bookErrorsSaver(nonEmptyFailedBooks)
    }

    val reportModel = buildProcessReportModel(validationReport)

    // Append the initial failure count to the process report
    return IntegrationOutcome.Integrated(
        reportModel.copy(
            externalErrorsCount = reportModel.externalErrorsCount + failedBooks.size,
            bookProcessedCount = reportModel.bookProcessedCount + failedBooks.size
        )
    )
}

/** A book refused as invalid gives an error with its id; only a save that failed gives an external one. */
private fun BooksValidationResult.saveFailed(): Boolean =
    this is BooksValidationResult.ValidationFailure && errors.any { it is EncounteredExternalError }

fun collectedBookToBookInfo(collectedBook: CollectedBook): BookInfo = collectedBook.bookInfo
