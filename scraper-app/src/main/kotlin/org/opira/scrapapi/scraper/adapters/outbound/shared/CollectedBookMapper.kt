package org.opira.scrapapi.scraper.adapters.outbound.shared

import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.common.utils.secureGoogleCoverUrl
import org.opira.scrapapi.scraper.adapters.outbound.google.Volume

private const val ISBN_13 = "ISBN_13"
private const val ISBN_10 = "ISBN_10"

fun volumeToCollectedBookInfos(volume: Volume): CollectedBook {
    val industryIdentifiers = volume.volumeInfo?.industryIdentifiers ?: listOf()
    return CollectedBook(BookInfo.ApiBookInfo(
        title = volume.volumeInfo?.title,
        price = volume.saleInfo?.retailPrice?.amount?.toString(),
        cover = volume.volumeInfo?.imageLinks?.thumbnail?.let(::secureGoogleCoverUrl),
        category = volume.volumeInfo?.categories?.joinToString(","),
        detailUrl = volume.selfLink,
        description = volume.volumeInfo?.description,
        isbn = industryIdentifiers.firstOrNull { it.type == ISBN_13 }?.identifier
            ?: industryIdentifiers.firstOrNull { it.type == ISBN_10 }?.identifier
            ?: volume.volumeInfo?.industryIdentifiers?.firstOrNull()?.identifier,
        id = volume.id,
        authors = volume.volumeInfo?.authors,
        publishedDate = volume.volumeInfo?.publishedDate,
        pageCount = volume.volumeInfo?.pageCount,
        language = volume.volumeInfo?.language ?: volume.accessInfo?.country,
    ))
}
