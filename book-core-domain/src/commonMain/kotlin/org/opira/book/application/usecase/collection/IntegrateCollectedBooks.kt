package org.opira.book.application.usecase.collection

import arrow.core.toNonEmptyListOrNone
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookSaver
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.usecase.utils.buildProcessReportModel
import org.opira.book.domain.model.book.model.AccessRefusedError
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.PageParsingError
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.model.SourceUnavailableError
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError as ScrapingAccessRefusedError

/**
 * Integrates collected books: records the failures, copies the covers of the sources in [copiedCoverSources] into the
 * stack's storage ([archiveCovers], reusing a copy already made), then saves the collected records and validates and saves the books, both with
 * the copied covers.
 */
context(
    collectedBookSaver: CollectedBookSaver,
    booksValidatorSaver: BooksValidationStorageUseCase,
    bookErrorsSaver: BookErrorsSaver,
    archiveCover: CoverArchiver,
    findCoverCopies: ArchivedCoverFinder
)
suspend fun integrateCollectedBooks(
    books: List<CollectedBookInfos>,
    copiedCoverSources: Set<CoverSource>,
    authorsRequired: Boolean = true
): ProcessReportModel {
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

    failedBooks.toNonEmptyListOrNone().onSome { nonEmptyFailedBooks ->
        bookErrorsSaver(nonEmptyFailedBooks)
    }

    collectedBookSaver(successfulBooks)

    val validationReport = booksValidatorSaver(
        bookInfos = bookInfos,
        authorsRequired = authorsRequired,
        bookErrorsSaver = bookErrorsSaver
    )

    val reportModel = buildProcessReportModel(validationReport)

    // Append the initial failure count to the process report
    return reportModel.copy(
        externalErrorsCount = reportModel.externalErrorsCount + failedBooks.size,
        bookProcessedCount = reportModel.bookProcessedCount + failedBooks.size
    )
}

fun collectedBookToBookInfo(collectedBook: CollectedBook): BookInfo = collectedBook.bookInfo
