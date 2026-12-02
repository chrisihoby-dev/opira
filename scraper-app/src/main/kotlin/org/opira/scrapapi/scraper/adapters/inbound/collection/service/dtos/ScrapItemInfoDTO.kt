package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import kotlinx.serialization.Serializable
import org.opira.book.domain.model.book.scraped.CollectedBookInfos

@Serializable
sealed interface ScrapItemInfoDto {
    @Serializable
    data class ScrapedBookDto(
        val title: String? = null,
        val price: String? = null,
        val cover: String? = null,
        val category: String? = null,
        val detailUrl: String? = null,
        val description: String? = null,
        val isbn: String? = null,
        val authors: List<String>? = null,
        val publishedDate: String? = null,
        val pageCount: Int? = null,
        val language: String? = null,
        val id: String,
    ) : ScrapItemInfoDto

    @Serializable
    data class ScrapPageErrorDto(val error: String, val pageUrl: String) : ScrapItemInfoDto

    @Serializable
    data class ScrapProcessErrorDto(val error: String) : ScrapItemInfoDto

    @Serializable
    data class ScrapAccessRefusedErrorDto(val error: String, val pageUrl: String?) : ScrapItemInfoDto
}

fun CollectedBookInfos.toDto(): ScrapItemInfoDto = when (this) {
    is CollectedBookInfos.CollectedBook -> ScrapItemInfoDto.ScrapedBookDto(
        title = bookInfo.title,
        price = bookInfo.price,
        cover = bookInfo.cover,
        category = bookInfo.category,
        detailUrl = bookInfo.detailUrl,
        description = bookInfo.description,
        isbn = bookInfo.isbn,
        authors = bookInfo.authors,
        publishedDate = bookInfo.publishedDate,
        pageCount = bookInfo.pageCount,
        language = bookInfo.language,
        id = bookInfo.id
    )
    is CollectedBookInfos.AccessRefusedError -> ScrapItemInfoDto.ScrapAccessRefusedErrorDto(error, pageUrl)
    is CollectedBookInfos.BookPageError -> ScrapItemInfoDto.ScrapPageErrorDto(error, pageUrl)
    is CollectedBookInfos.CollectionProcessError -> ScrapItemInfoDto.ScrapProcessErrorDto(error)
}
