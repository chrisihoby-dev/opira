package org.opira.bookapi.application.adapters.outbound.persistence.mappers

import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookCollectionDb
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource
import org.opira.bookapi.application.adapters.outbound.persistence.model.BrutBook

fun collectedBookInfosToBookCollectionDb(collectedBook: CollectedBook): BookCollectionDb =
    BookCollectionDb(
        source = when (collectedBook.bookInfo) {
            is BookInfo.ScrapedBookInfo -> BookSource.SCRAP
            is BookInfo.ApiBookInfo -> BookSource.API
        },
        brut = BrutBook(
            title = collectedBook.bookInfo.title ?: "",
            bookId = collectedBook.bookInfo.id,
            price = collectedBook.bookInfo.price ?: "",
            cover = collectedBook.bookInfo.cover ?: "",
            originalCover = collectedBook.bookInfo.originalCover,
            category = collectedBook.bookInfo.category ?: "",
            detailUrl = collectedBook.bookInfo.detailUrl ?: "",
            description = collectedBook.bookInfo.description,
            isbn = collectedBook.bookInfo.isbn,
            authors = collectedBook.bookInfo.authors,
            publishedDate = collectedBook.bookInfo.publishedDate,
            pageCount = collectedBook.bookInfo.pageCount,
            language = collectedBook.bookInfo.language,
            downloadLinks = collectedBook.bookInfo.downloadLinks,
            collectedBy = collectedBook.bookInfo.collectedBy,
        )
    )


