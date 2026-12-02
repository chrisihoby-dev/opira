package org.opira.book.application.usecase.collection

import arrow.core.toNonEmptyListOrNone
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookSaver
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.usecase.utils.buildProcessReportModel
import org.opira.book.domain.model.book.model.AccessRefusedError
import org.opira.book.domain.model.book.model.PageParsingError
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.model.SourceUnavailableError
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError as ScrapingAccessRefusedError

context(
    collectedBookSaver: CollectedBookSaver,
    booksValidatorSaver: BooksValidationStorageUseCase,
    bookErrorsSaver: BookErrorsSaver
)
suspend fun integrateCollectedBooks(
    books: List<CollectedBookInfos>,
    authorsRequired: Boolean = true
): ProcessReportModel {
    val successfulBooks = books.filterIsInstance<CollectedBook>()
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

    val bookInfos = successfulBooks.map(::collectedBookToBookInfo)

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
