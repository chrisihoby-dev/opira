package org.opira.bookapi.application.adapters.inbound.collection.service.mappers

import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.common.dtos.ACCESS_REFUSED_ERROR_PREFIX
import org.opira.common.dtos.CollectedBookDto

fun bookFromScrap(collectedBookDto: CollectedBookDto): CollectedBookInfos =
    when (collectedBookDto) {
        is CollectedBookDto.ScrapedBook -> CollectedBook(
            BookInfo.ScrapedBookInfo(
            title = collectedBookDto.title,
            price = collectedBookDto.price,
            cover = collectedBookDto.cover,
            category = collectedBookDto.category,
            detailUrl = collectedBookDto.detailUrl,
            description = collectedBookDto.description,
            isbn = collectedBookDto.isbn,
            id = collectedBookDto.id,
            authors = collectedBookDto.authors,
            publishedDate = collectedBookDto.publishedDate,
            language = collectedBookDto.language,
            pageCount = collectedBookDto.pageCount,
            downloadLinks = collectedBookDto.downloadLinks,
            collectedBy = collectedBookDto.collectedBy,
        )
        )
        is CollectedBookDto.ApiBook -> CollectedBook(
            BookInfo.ApiBookInfo(
            title = collectedBookDto.title,
            price = collectedBookDto.price,
            cover = collectedBookDto.cover,
            category = collectedBookDto.category,
            detailUrl = collectedBookDto.detailUrl,
            description = collectedBookDto.description,
            isbn = collectedBookDto.isbn,
            id = collectedBookDto.id,
            authors = collectedBookDto.authors,
            publishedDate = collectedBookDto.publishedDate,
            language = collectedBookDto.language,
            pageCount = collectedBookDto.pageCount,
            previewLink = collectedBookDto.previewLink,
            collectedBy = collectedBookDto.collectedBy,
            downloadLinks = collectedBookDto.downloadLinks,
            provenance = provenanceOf(collectedBookDto.fieldOrigins, collectedBookDto.fieldSources),
        )
        )
        is CollectedBookDto.Error -> {
            val url = collectedBookDto.detailUrl
            if (url != null) {
                if (collectedBookDto.errorMessage?.startsWith(ACCESS_REFUSED_ERROR_PREFIX) == true) {
                    AccessRefusedError(collectedBookDto.errorMessage ?: "Unknown error", url)
                } else {
                    BookPageError(collectedBookDto.errorMessage ?: "Unknown error", url)
                }
            } else {
                CollectionProcessError(collectedBookDto.errorMessage ?: "Unknown error")
            }
        }
    }

/** The provenance a collected API record declares, keeping only known fields and origins. */
private fun provenanceOf(
    origins: Map<String, String>?,
    sources: Map<String, String>?,
): Map<MissingField, FieldProvenance> = origins.orEmpty().mapNotNull { (key, origin) ->
    val field = MissingField.fromKey(key)
    val kind = FieldOrigin.entries.firstOrNull { it.name == origin }
    if (field != null && kind != null) field to FieldProvenance(kind, sources?.get(key)) else null
}.toMap()
